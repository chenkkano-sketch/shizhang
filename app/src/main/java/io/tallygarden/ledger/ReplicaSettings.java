package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.text.LineBreaker;
import android.net.Uri;
import android.os.Build;
import android.text.InputFilter;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/** Settings views delegate operations that act on the ledger or platform to the host. */
final class ReplicaSettings {
    enum Page {
        ROOT("设置"), LEDGER("记账"), AUTO_BOOKING("自动记账"), MERCHANT_MEMORY("管理商家记忆"), STABILITY("稳定运行设置"),
        NETWORK("联网"), ASSISTANT("AI 助手"), EXCHANGE("汇率"),
        DATA("数据"), APPEARANCE("外观"), EXPERIENCE("体验"), REMINDERS("账单提醒"), ABOUT("关于"),
        CHANGELOG("更新记录"), LICENSES("第三方许可");

        final String title;
        Page(String title) { this.title = title; }
    }

    enum Action {
        EDIT_BUDGET, OPEN_CATEGORIES, OPEN_BILLS, EDIT_START_DATE, REMINDER_TIME,
        REMINDER_TEST, REMINDER_PERMISSION, REMINDER_EXACT_PERMISSION, UPDATE_RATES, MANUAL_RATE, EXPORT_BACKUP, IMPORT_BACKUP,
        IMPORT_WECHAT, IMPORT_ALIPAY, CLEAR_DEMO, SWITCH_DEMO, TEST_AI, PREFERENCE_CHANGED
    }

    static final String WEATHER_ENABLED = "calendar_weather";
    static final String FILM_ENABLED = "wallet_protection_film";
    static final String PREDICTIVE_BACK = "predictive_back";
    static final String REAL_MONEY = "overview_real_money";
    static final String VIBRATION = "vibration";
    static final String THEME = "appearance_theme";
    static final String BASE_CURRENCY = "base_currency";
    static final String NETWORK_ENABLED = "network_enabled";
    static final String AUTO_UPDATE_RATES = "auto_update_rates";
    // Round-trip this field in older backups only. No automatic update source is configured.
    static final String LEGACY_CHECK_UPDATES = "check_updates";
    static final String AI_ONLINE = "ai_online";
    static final String AUTO_POST = "auto_post_bills";
    static final String HIDE_AMOUNTS = "hide_amounts";
    static final String REMINDER_ENABLED = "bill_reminder_enabled";

    private static final int ORANGE = 0xffba3809;
    private static final int RED = 0xffec3529;
    private static final int WHITE = 0xfffdfdfd;
    private static final RectF BILL_ICON = new RectF(0, 0, 24, 24);
    private static final Typeface REGULAR = Typeface.create("sans-serif", Typeface.NORMAL);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final Typeface BLACK = Typeface.create("sans-serif-black", Typeface.NORMAL);
    private static final String[] PROVIDERS = {"gemini", "deepseek", "openai"};
    private static final String[] PROVIDER_NAMES = {"Gemini", "DeepSeek", "OpenAI 兼容"};
    private static final String[][] GEMINI_MODELS = {
            {"gemini-flash-latest", "Gemini Flash", "默认 · 自动用最新的 Flash"},
            {"gemini-4-neon", "Gemini 4 Neon", "2026.11 · 回答更细，慢一些，比 Flash 贵"},
            {"gemini-4-hydrogen", "Gemini 4 Hydrogen", "2026.11 · Gemini 4 里最快，适合日常查账"},
            {"gemini-4-carbon", "Gemini 4 Carbon", "2026.11 · 最会推理，最慢、最贵"},
            {"gemini-3.8-flash", "Gemini 3.8 Flash", "2026.9 · 最新的 Flash，快，省额度"},
            {"gemini-3.6-flash", "Gemini 3.6 Flash", "2026.7 · 上一代 Flash"}
    };
    private static final String[][] DEEPSEEK_MODELS = {
            {"deepseek-chat", "DeepSeek Chat", "默认 · 快速非思考模式，日常查账最快最省"},
            {"deepseek-flash", "DeepSeek Flash", "官方快模型 · 支持思考与查账工具调用"},
            {"deepseek-v4-pro", "DeepSeek V4 Pro", "旗舰思考模型 · 适合复杂账单分析，耗时略长"},
            {"deepseek-reasoner", "DeepSeek Reasoner", "思考模式别名 · 自动跟随官方最新思考模型"}
    };
    private static final String[][] OPENAI_PRESETS = {
            {"通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus"},
            {"Kimi", "https://api.moonshot.cn/v1", "moonshot-v1-8k"},
            {"智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash"},
            {"硅基流动", "https://api.siliconflow.cn/v1", "deepseek-ai/DeepSeek-V3"},
            {"豆包", "https://ark.cn-beijing.volces.com/api/v3", "doubao-1-5-pro-32k-250115"},
            {"OpenAI", "https://api.openai.com/v1", "gpt-4o-mini"},
            {"OpenRouter", "https://openrouter.ai/api/v1", "openai/gpt-4o-mini"}
    };
    private static final String[] THEMES = {"system", "light", "dark"};
    private static final String[] THEME_LABELS = {"跟随系统", "浅色", "深色"};
    private static final String[] FIAT_CODES = {"CNY", "USD", "EUR", "GBP", "HKD", "TWD", "JPY", "KRW", "CAD", "TRY"};
    private static final String[] FIAT_NAMES = {"人民币", "美元", "欧元", "英镑", "港币", "新台币", "日元", "韩元", "加拿大元", "土耳其里拉"};
    private static final String[] ASSET_CODES = {"USDT", "USDC", "BTC", "ETH", "SOL", "BNB"};

    private final Activity host;
    private View pageBackdrop;
    private final SharedPreferences prefs;
    private final Consumer<Page> open;
    private final Runnable back;
    private final BiConsumer<Action, String> actions;
    private final Function<String, String> values;

    private LinearLayout parent;
    private Page current;
    private final Runnable refreshAutoBooking = () -> {
        if (current == Page.AUTO_BOOKING && parent.isShown()) build();
    };
    private int paper;
    private int panel;
    private int ink;
    private int muted;
    private int faded;
    private boolean dark;

    ReplicaSettings(Activity host, SharedPreferences prefs, Consumer<Page> open, Runnable back,
            BiConsumer<Action, String> actions, Function<String, String> values) {
        this.host = host;
        this.prefs = prefs;
        this.open = open;
        this.back = back;
        this.actions = actions;
        this.values = values;
    }

    void build(LinearLayout parent, Page page, View backdrop) {
        this.pageBackdrop = backdrop;
        this.parent = parent;
        this.current = page;
        build();
    }

    private void build() {
        applyPalette();
        parent.removeAllViews();
        parent.setBackgroundColor(paper);
        parent.setClipChildren(false);
        parent.setClipToPadding(false);
        padding(parent, 16, 10, 16, 25);
        addToolbar();
        if (DemoMode.enabled(host) && (current == Page.AUTO_BOOKING || current == Page.MERCHANT_MEMORY
                || current == Page.STABILITY || current == Page.REMINDERS || current == Page.ASSISTANT
                || current == Page.NETWORK)) {
            link(card(20), "hidden", "演示期间已暂停", "关闭「使用示例数据」后可继续使用此功能。",
                    "数据", () -> open.accept(Page.DATA));
            return;
        }
        switch (current) {
            case ROOT: showRoot(); break;
            case LEDGER: showLedger(); break;
            case AUTO_BOOKING: showAutoBooking(); break;
            case MERCHANT_MEMORY: new MerchantCorrectionSettings(host).show(parent); break;
            case STABILITY: showStability(); break;
            case NETWORK: showNetwork(); break;
            case ASSISTANT: showAssistant(); break;
            case EXCHANGE: showExchange(); break;
            case DATA: showData(); break;
            case APPEARANCE: showAppearance(); break;
            case EXPERIENCE: showExperience(); break;
            case REMINDERS: showReminders(); break;
            case ABOUT: showAbout(); break;
            case CHANGELOG: showChangelog(); break;
            case LICENSES: showLicenses(); break;
            default: throw new IllegalStateException("Unknown settings page: " + current);
        }
    }

    private void applyPalette() {
        dark = ThemeColors.dark(host);
        paper = ThemeColors.surface(host, 0xfff1f1f3);
        panel = ThemeColors.surface(host, WHITE);
        ink = ThemeColors.text(host, 0xff1c1c1e);
        muted = ThemeColors.text(host, 0xff64666d);
        faded = dark ? 0xff727279 : 0xff94959b;
    }

    private void addToolbar() {
        LinearLayout toolbar = horizontal();
        padding(toolbar, 2, 0, 0, 0);
        toolbar.setClipChildren(false);
        toolbar.setClipToPadding(false);
        GlassSurface button = new GlassSurface(host, 24);
        button.styleControl(false);
        button.setBackdrop(pageBackdrop);
        Icon arrow = new Icon("back", ink);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        button.addView(arrow, new FrameLayout.LayoutParams(-1, -1));
        button.setContentDescription("返回");
        button.setOnClickListener(view -> back.run());
        toolbar.addView(button, new LinearLayout.LayoutParams(dp(46), dp(46)));
        TextView title = text(current.title, 23, ink, BLACK);
        LinearLayout.LayoutParams next = new LinearLayout.LayoutParams(0, -2, 1);
        next.setMarginStart(dp(14));
        toolbar.addView(title, next);
        parent.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(46)));
    }

    private void showRoot() {
        boolean presenting = DemoMode.enabled(host);
        LinearLayout ledger = card(20);
        link(ledger, "book", "记账", "每月预算、分类、常用平台、周期账单", "", () -> open.accept(Page.LEDGER));
        if (!presenting) {
            link(ledger, "scan", "自动记账", "主动识别、悬浮球和截屏记账", AutoBooking.status(host),
                    () -> open.accept(Page.AUTO_BOOKING));
            boolean reminderAllowed = reminderAllowed();
            link(ledger, reminderAllowed ? "bell" : "warning", "账单提醒",
                    value("reminder_status", reminderAllowed ? "按账单设置发送通知" : "系统没允许发送通知"),
                    value("reminder_time", LedgerReminders.timeLabel(host)), () -> open.accept(Page.REMINDERS),
                    reminderAllowed ? ink : ORANGE);
        }

        LinearLayout network = card(18);
        if (!presenting) {
            boolean online = networkAllowed();
            link(network, "globe", "联网", "更新汇率、AI 助手", online ? "开着" : "关着", () -> open.accept(Page.NETWORK));
            AiGateway.Config config = AiGateway.config(host);
            link(network, "spark", "AI 助手", "DeepSeek、Gemini、OpenAI 兼容",
                    config.keyPresent ? providerName(config.provider) : "未设置", () -> open.accept(Page.ASSISTANT));
        }
        link(network, "money", "汇率", "本位币、各币种折合多少", currencyName(base()), () -> open.accept(Page.EXCHANGE));

        LinearLayout app = card(18);
        link(app, "database", "数据", presenting ? "正在使用示例数据，原账本已隐藏" : "示例数据、备份、微信和支付宝账单导入",
                presenting ? "演示中" : "", () -> open.accept(Page.DATA));
        link(app, "theme", "外观", "深色模式、真实钱币、日历天气、保护膜", themeLabel(), () -> open.accept(Page.APPEARANCE));
        link(app, "device", "体验", "震动反馈、预测性返回", "",
                () -> open.accept(Page.EXPERIENCE));
        link(app, "info", "关于" + host.getString(R.string.app_name), "版本、更新记录与许可", "", () -> open.accept(Page.ABOUT));
    }

    private void showLedger() {
        LinearLayout group = card(20);
        link(group, "target", "每月预算", "", value("budget", "未设置"), action(Action.EDIT_BUDGET));
        link(group, "categories", "分类管理", "收支分类、二级分类与排序", value("category_count", "0") + " 个", action(Action.OPEN_CATEGORIES));

        LinearLayout apps = card(18);
        String mode = FrequentApps.mode(host);
        link(apps, "app-strip", "常用平台栏", "",
                FrequentApps.AFTER_CATEGORIES.equals(mode) ? "分类下方" : frequentAppModeName(mode),
                () -> chooseFrequentAppMode(mode));
        link(apps, "app-order", "管理常用平台", "", new FrequentApps(host).items().size() + " 个",
                () -> new FrequentAppSettings(host).show(this::build));

        LinearLayout bills = card(18);
        link(bills, "overview", "周期账单", "", "已启用 " + value("rules_count", "0") + " 项", action(Action.OPEN_BILLS));
        toggle(bills, "repeat", "到期自动记账", "", prefs.getBoolean(AUTO_POST, true), true,
                enabled -> setBoolean(AUTO_POST, enabled, false));
        link(bills, "calendar", "记账起始日", "", value("bill_start", "未设置"), action(Action.EDIT_START_DATE));
    }

    private String frequentAppModeName(String mode) {
        if (FrequentApps.OFF.equals(mode)) return "关闭";
        if (FrequentApps.FIXED.equals(mode)) return "固定显示";
        return "显示在所有分类下方";
    }

    private void chooseFrequentAppMode(String currentMode) {
        LinearLayout choices = vertical();
        padding(choices, 12, 2, 12, 20);
        Dialog sheet = settingsSheet("常用平台栏", choices, true);
        String[] modes = {FrequentApps.AFTER_CATEGORIES, FrequentApps.FIXED, FrequentApps.OFF};
        for (String mode : modes) {
            boolean selected = mode.equals(currentMode);
            addSheetChoice(choices, frequentAppModeName(mode), "", selected, () -> {
                sheet.dismiss();
                if (!selected) setString(FrequentApps.MODE, mode);
            });
        }
        sheet.show();
    }

    private void showAutoBooking() {
        AutoBookingService.onStatusChanged(refreshAutoBooking);
        boolean active = AutoBooking.active(host);
        boolean floating = AutoBooking.floating(host);
        boolean enabled = AutoBooking.enabled(host);
        boolean images = AutoBooking.hasImages(host);
        boolean service = AutoBooking.serviceEnabled(host);
        LinearLayout group = card(20);
        recognitionOption(group, "scan", "主动识别", "识别微信支付、支付宝、美团、淘宝和饿了么的已付账单。提示中点「记账」直接保存，点「修改」先核对。",
                active, true,
                "手机解锁后，盔盔记账会通过无障碍服务读取微信、支付宝、美团、美团外卖、淘宝（含闪购）和饿了么的可见文字。"
                        + "判断是否为账单时，也可能读到聊天等其他页面的内容。\n\n"
                        + "仅在本机分析，不保存或上传页面原文，也不操作这些应用。识别到支出后显示金额、日期、分类和账户。点「记账」直接保存，点「修改」可先调整。自动读取画面需要另行开启。",
                checked -> setRecognition(AutoBooking.ACTIVE, checked));
        boolean supportsWindowCapture = Build.VERSION.SDK_INT >= 34;
        recognitionOption(group, "target", "画面辅助识别",
                !supportsWindowCapture ? "需要 Android 14 或更高版本。"
                        : !active ? "请先开启「主动识别」。此开关统一控制上述五种场景的画面识别。"
                        : "适用于上述五种场景。检测到支付或订单线索，但无法从文字识别账单时，自动读取当前应用窗口画面。无需照片权限。",
                AutoBooking.windowOcr(host), supportsWindowCapture && active,
                "仅限微信、支付宝、美团、美团外卖、淘宝（含闪购）和饿了么。检测到支付或订单线索但无法从文字识别账单时，盔盔记账会通过无障碍服务自动截取当前应用窗口，无需逐次确认。\n\n"
                        + "画面可能包含订单列表、收货信息、聊天等非账单内容。受安全保护的窗口可能无法截取。\n\n"
                        + "画面和识别原文仅在本机内存中处理，不另存、不上传，无需相册权限。ML Kit 会向 Google 发送性能和使用统计。\n\n"
                        + "识别后先询问是否记账。关闭此功能或「主动识别」即可撤销画面读取授权。",
                checked -> setRecognition(AutoBooking.WINDOW_OCR, checked));
        recognitionOption(group, "floating", "悬浮球记账",
                "进入淘宝、支付宝、京东、美团或拼多多时显示。点球识别，拖到左右边缘收成白条，点白条展开。",
                floating, true,
                "手机解锁时，通过无障碍服务判断前台应用，只在淘宝、支付宝、京东、美团和拼多多中显示透明悬浮球。可单独开启，无需照片权限。\n\n"
                        + (supportsWindowCapture
                        ? "点球后读取当前窗口的可见文字。金额不明确或没有商家线索时，尝试截取这一个窗口在本机识别。画面可能包含其他订单或收货信息。ML Kit 会发送性能和使用统计。\n\n"
                        : "点球后读取当前窗口的可见文字。此系统版本不支持单独截取应用窗口，识别不到的内容可手动补填。\n\n")
                        + "画面和识别原文不另存、不上传。点商家栏可选择店名或手动填写。核对后点「完成」入账。关闭此开关即停用悬浮球。",
                checked -> setRecognition(AutoBooking.FLOATING, checked));
        toggle(group, "film", "截屏自动记账", "在任意应用截屏后，从右下方询问是否记账。", enabled, true, checked -> {
            AutoBooking.preferences(host).edit().putBoolean(AutoBooking.ENABLED, checked).apply();
            build();
            if (checked && !images) AutoBooking.requestImages(host);
            else if (checked && !service) AutoBooking.openAccessibility(host);
        });

        boolean cleanup = ScreenshotFolder.selected(host) != null;
        if (enabled || cleanup) {
            toggle(group, "trash", "记账后自动删除截图", cleanup
                            ? "截屏记账保存成功后永久删除本次截图，不再询问。关闭开关可取消文件夹授权。"
                            : "请选择 Screenshots 文件夹。截屏记账保存成功后永久删除本次截图，不再询问。",
                    cleanup, true, checked -> {
                        if (checked) ScreenshotFolder.choose(host);
                        else ScreenshotFolder.disable(host);
                        build();
                    });
        }

        LinearLayout corrections = card(18);
        boolean correcting = MerchantCorrections.enabled(host);
        toggle(corrections, "spark", "自动修正", "保存支出时记住原识别店名和你的修改。下次自动修正同一错名，沿用商家分类和账户。关闭后保留记忆，同时关闭一键记账。",
                correcting, true, checked -> {
                    MerchantCorrections.setEnabled(host, checked);
                    build();
                });
        recognitionOption(corrections, "book", "常用商家一键记账", correcting
                        ? "截屏提示中点「是」，已有商家记忆且记过至少两笔的支出可直接保存。信息不全时仍需核对。"
                        : "请先开启「自动修正」，再单独开启一键记账。",
                MerchantCorrections.quickEnabled(host), correcting,
                "如果账本中已有同一商家的至少两笔支出，且已记住这家店的分类和账户，就能一键记账。旧记录也计入，开启后立即生效。\n\n"
                        + "点截屏提示的「是」，会按本次识别的金额和记忆中的分类、账户直接保存，跳过核对表单。保存成功后会显示简短提示。\n\n"
                        + "如果无法确认商家、金额、分类或账户，仍会打开表单请你核对。\n\n"
                        + "若已开启「记账后自动删除截图」，截屏一键记账成功后也会永久删除本次截图，不再询问。",
                checked -> {
                    MerchantCorrections.setQuickEnabled(host, checked);
                    build();
                });
        link(corrections, "app-order", "管理商家记忆", "添加店名纠错，管理分类和账户，不影响已有流水。", "",
                () -> open.accept(Page.MERCHANT_MEMORY));

        LinearLayout permissions = card(18);
        link(permissions, "device", "无障碍服务", service ? "按上方开启的方式识别，在当前应用上方显示记账提示。"
                        : "在系统无障碍设置中开启「" + host.getString(R.string.auto_booking_service) + "」。",
                service ? "已开启" : "去开启", () -> AutoBooking.openAccessibility(host),
                (active || enabled || floating) && !service ? ORANGE : ink);
        if (enabled) {
            link(permissions, "film", "照片访问", images ? "在系统相册中检测新保存的截屏。"
                            : "截屏记账需要「允许所有照片」，仅选部分照片无法检测新截屏。",
                    images ? "已允许" : AutoBooking.partialImages(host) ? "部分允许" : "去授权",
                    () -> AutoBooking.requestImages(host), images ? ink : ORANGE);
        }

        if (service && (active || floating || enabled && images)) {
            boolean watchingPages = AutoBookingService.isWatchingPages();
            boolean watchingScreenshots = AutoBookingService.isWatchingScreenshots();
            boolean watchingFloating = AutoBookingService.isWatchingFloating();
            boolean watching = watchingPages || watchingScreenshots || watchingFloating;
            boolean partial = watching && ((active && !watchingPages) || (enabled && !watchingScreenshots)
                    || (floating && !watchingFloating));
            String time = AutoBookingService.lastCaptureTime();
            String help = watchingPages ? "主动识别已连接，可打开一笔微信支付账单试试。" : "";
            if (watchingFloating) help += "进入支持的应用即可看到右侧悬浮球。";
            if (watchingScreenshots) help += time.isEmpty() ? "可以直接在本页截屏，检查是否弹出询问。"
                    : "最近检测到截屏的时间为 " + time + "。";
            if (partial) help += !images && enabled ? "截屏记账还需照片权限。"
                    : (floating && !watchingFloating ? "悬浮球" : active && !watchingPages ? "主动识别" : "截屏记账")
                    + "未连接，请重新开启无障碍服务。";
            link(permissions, "send", watching ? "测试右侧提示" : "重新连接服务",
                    watching ? help : "服务未连接，请在系统无障碍设置中关闭后再开启。",
                    partial ? "部分开启" : watching ? "监听中" : "未连接", () -> {
                        if (watching) AutoBookingService.testPrompt(host);
                        else AutoBooking.openAccessibility(host);
                    }, watching && !partial ? ink : ORANGE);
        }

        link(card(18), "shield", "稳定运行设置", "在其他应用没有记账提示时，检查后台运行和省电设置。", "",
                () -> open.accept(Page.STABILITY));

        LinearLayout details = card(18);
        line(details, "info", "主动识别范围", "开启后读取上述应用的可见文字，可能包括非账单页面。另行开启「画面辅助识别」后，疑似支付或订单页面才会触发窗口截取。受保护的窗口可能无法识别。画面和原文仅在本机内存中处理，不上传、不另存。",
                "", null, null, false, ink, false);
        line(details, "floating", "悬浮球使用说明", "可拖动调整位置，点白条只会展开。点球识别后会打开核对表单，无法确定金额时请手动填写。"
                        + (supportsWindowCapture ? "文字不足时可读取当前窗口画面，不写入相册。" : "此系统版本仅支持文字识别。"),
                "", null, null, false, ink, false);
        line(details, "film", "手动截屏识别范围", "通过相册检测你保存的截屏，也支持小米系统的截屏预览信号。选择「是」后才在本机读取这张截图。截图和识别原文不会上传或另存。ML Kit 会向 Google 发送性能和使用统计。",
                "", null, null, false, ink, false);
        line(details, "book", "确认与保存", "主动识别提示中点「记账」直接保存，点「修改」可先调整。核对表单中点「完成」保存，返回或下拉顶部白条放弃。保存后，概览和日历会定位到入账日期。",
                "", null, null, false, ink, false);
    }

    // Wait for explicit confirmation. Back and outside taps leave the switch off.
    private void recognitionOption(LinearLayout group, String icon, String title, String detail,
                                   boolean checked, boolean allowed, String disclosure, Consumer<Boolean> update) {
        LedgerSwitch control = new LedgerSwitch(host, checked, allowed);
        control.setContentDescription(title);
        if (allowed) control.setOnClickListener(view -> {
            if (checked) update.accept(false);
            else LedgerModal.confirm(host, LedgerModal.Mark.POST, "开启" + title + "？", disclosure,
                    "取消", "同意并开启", () -> update.accept(true));
        });
        line(group, icon, title, detail, "", control, allowed ? control::performClick : null,
                false, allowed ? ink : faded, !allowed);
    }

    private void setRecognition(String key, boolean enabled) {
        if (enabled && AutoBooking.WINDOW_OCR.equals(key)
                && (Build.VERSION.SDK_INT < 34 || !AutoBooking.active(host))) return;
        SharedPreferences.Editor edit = AutoBooking.preferences(host).edit().putBoolean(key, enabled);
        if (!enabled && AutoBooking.ACTIVE.equals(key)) edit.remove(AutoBooking.WINDOW_OCR);
        edit.apply();
        build();
        if (enabled && !AutoBooking.serviceEnabled(host)) AutoBooking.openAccessibility(host);
    }

    private void showStability() {
        boolean xiaomi = StabilitySettings.isXiaomi();
        String appName = host.getString(R.string.app_name);
        LinearLayout app = card(20);
        link(app, "chip", "允许后台运行", xiaomi
                        ? "在「省电策略」中选择「无限制」，避免切换应用后监听暂停。"
                        : "在「" + appName + "」的电池设置中允许后台活动，避免监听暂停。",
                "去设置", () -> StabilitySettings.background(host));
        link(app, "refresh", "允许自启动", xiaomi
                        ? "在「自启动管理」中打开「" + appName + "」的开关。"
                        : "在系统的应用启动管理中允许「" + appName + "」自启动。",
                "去设置", () -> StabilitySettings.autostart(host));
        link(app, "lock", "应用后台锁定", "在最近任务中锁定「" + appName + "」，防止一键清理时被关闭。",
                "查看步骤", () -> StabilitySettings.lockTask(host));

        boolean saving = host.getSystemService(android.os.PowerManager.class).isPowerSaveMode();
        link(card(18), "battery", "关闭省电模式", xiaomi
                        ? "将手机的「当前模式」改为「均衡模式」。此设置影响整部手机。"
                        : "在系统电池设置中关闭省电模式。此设置影响整部手机。",
                saving ? "省电中" : "已关闭", () -> StabilitySettings.batterySaver(host), saving ? ORANGE : ink);
        line(card(18), "info", "检查记账提示", "允许后台运行可能增加耗电。开启主动识别后，可打开微信支付的账单详情，停留几秒查看提示。开启截屏记账后，也可以在任意应用截屏测试。",
                "", null, null, false, ink, false);
    }

    private void showNetwork() {
        LinearLayout group = card(20);
        boolean allowed = networkAllowed();
        toggle(group, "globe", "允许联网", "更新汇率、AI 助手会用到。关掉后这两项不联网，账本只存在本机。",
                allowed, true, enabled -> setBoolean(NETWORK_ENABLED, enabled, true));
        toggle(group, "refresh", "打开时自动更新汇率", "每天最多一次",
                allowed && prefs.getBoolean(AUTO_UPDATE_RATES, false), allowed,
                enabled -> setBoolean(AUTO_UPDATE_RATES, enabled, false));
    }

    private void showAssistant() {
        AiGateway.Config config = AiGateway.config(host);
        String name = providerName(config.provider);
        boolean allowed = networkAllowed();
        LinearLayout group = card(20);
        link(group, "server", "AI 服务商", providerSubtitle(config.provider), name, () -> chooseProvider(config));
        link(group, "key", name + " API Key", "填上之后，助手会用 " + name + " 回答更复杂的问题",
                config.keyPresent ? "已填写" : "去填", () -> editAiKey(config));
        boolean usable = allowed && config.keyPresent;
        String why = !allowed ? "要先在 设置 › 联网 里打开「允许联网」"
                : !config.keyPresent ? "要先填写 API Key"
                : "联网时会发送当前问题和相关查账汇总。流水明细和待扣清单只在本机展示。";
        toggle(group, "spark", "用 " + name + " 回答", why,
                usable && prefs.getBoolean(AI_ONLINE, false), usable, enabled -> setBoolean(AI_ONLINE, enabled, false));
        String[] preset = Arrays.stream(modelChoices(config.provider))
                .filter(model -> model[0].equals(config.model)).findFirst().orElse(null);
        String model = preset == null ? config.model : preset[1];
        String detail = preset == null ? "模型 ID：" + config.model : preset[2];
        link(group, "chip", "模型", detail, model, () -> chooseModel(config));
        if (usable) {
            LinearLayout checks = card(18);
            link(checks, "send", "测试连接", "发送一条测试消息，确认当前配置可用", "", action(Action.TEST_AI));
        }
    }

    private void showExchange() {
        LinearLayout top = card(20);
        String base = base();
        boolean allowed = networkAllowed();
        link(top, "money", "本位币", "合计、净资产、预算都按它算；账户和流水还是原来的币种",
                currencyName(base), this::chooseBase);
        if (!DemoMode.enabled(host)) link(top, "download", "联网更新汇率", allowed ? value("rate_status", "更新参考汇率") : "要先打开「允许联网」",
                allowed ? "更新" : "去打开", allowed ? action(Action.UPDATE_RATES) : () -> open.accept(Page.NETWORK));
        TextView label = text("1 单位折合" + currencyName(base), 14, muted, BOLD);
        padding(label, 7, 0, 0, 0);
        add(parent, label, 19);
        LinearLayout rates = card(10);
        for (int i = 0; i < FIAT_CODES.length; i++) addRate(rates, FIAT_CODES[i], FIAT_NAMES[i] + " " + FIAT_CODES[i], base);
        TextView asset = text("虚拟币", 14, muted, BOLD);
        padding(asset, 7, 0, 0, 0);
        add(parent, asset, 18);
        LinearLayout tokens = card(10);
        for (String code : ASSET_CODES) addRate(tokens, code, ExchangeRates.currencyName(code) + " " + code, base);
    }

    private void addRate(LinearLayout group, String code, String name, String base) {
        if (!code.equals(base)) {
            String rate = value("rate:" + code, "未设置");
            link(group, "", name, "", rate, () -> actions.accept(Action.MANUAL_RATE, code));
        }
    }

    private void showData() {
        boolean presenting = DemoMode.enabled(host);
        LinearLayout example = card(20);
        toggle(example, "hidden", "使用示例数据", presenting
                        ? "正在展示独立的示例账本。关闭后回到原账本，演示中的修改不会带回。"
                        : "分享或演示时隐藏原账本，改用独立的示例账本。关闭后可继续使用原账本。",
                presenting, true, enabled -> actions.accept(Action.SWITCH_DEMO, Boolean.toString(enabled)));
        if (presenting) {
            line(card(18), "info", "演示期间的隐私保护",
                    "导入导出、自动记账和账单提醒已暂停。每次开启都会重新载入示例，请勿在这里记录真实收支。",
                    "", null, null, false, ink, false);
            return;
        }
        LinearLayout bills = card(18);
        link(bills, "wechat", "导入微信账单", "微信支付 XLSX 文件，预览后追加收支",
                "", action(Action.IMPORT_WECHAT));
        link(bills, "alipay", "导入支付宝账单", "记账本或交易流水 CSV，预览后追加收支",
                "", action(Action.IMPORT_ALIPAY));
        LinearLayout group = card(18);
        link(group, "export", "导出数据", "将账本和设置备份为 JSON 文件",
                "", action(Action.EXPORT_BACKUP));
        link(group, "import", "导入数据", "从 JSON 备份恢复，会替换当前全部数据",
                "", action(Action.IMPORT_BACKUP));
        if (Boolean.parseBoolean(value("demo", "false"))) {
            link(card(18), "trash", "清空示例数据", "会清空当前账本，包括自己添加和导入的流水",
                    "", action(Action.CLEAR_DEMO), RED);
        }
    }

    private void showAppearance() {
        LinearLayout group = card(20);
        line(group, "theme", "深色模式", "选择「跟随系统」后，应用会随手机切换深浅色模式",
                "", null, null, false, ink, false);
        LinearLayout previews = horizontal();
        padding(previews, 16, 4, 16, 12);
        String chosen = prefs.getString(THEME, THEMES[0]);
        for (int i = 0; i < THEMES.length; i++) {
            int option = i;
            boolean selected = chosen.equals(THEMES[i]);
            LinearLayout example = vertical();
            example.setGravity(Gravity.CENTER_HORIZONTAL);
            ThemePreview thumbnail = new ThemePreview(option, selected);
            example.addView(thumbnail, new LinearLayout.LayoutParams(-1, dp(108)));
            LinearLayout name = horizontal();
            name.addView(new Radio(selected), new LinearLayout.LayoutParams(dp(18), dp(18)));
            TextView label = text(THEME_LABELS[i], 14, selected ? ink : muted, selected ? BOLD : REGULAR);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-2, -2);
            labelParams.setMarginStart(dp(5));
            name.addView(label, labelParams);
            add(example, name, 9);
            example.setContentDescription(THEME_LABELS[i]);
            example.setSelected(selected);
            example.setOnClickListener(view -> setString(THEME, THEMES[option]));
            LinearLayout.LayoutParams item = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) item.setMarginStart(dp(12));
            previews.addView(example, item);
        }
        add(group, previews, 0);
        toggle(group, "money", "真实钱币模式", "概览顶部按本位币显示纸币和硬币。下拉面板可放大钱币，轻点把手恢复。藏起金额时，钱币也会隐藏。",
                prefs.getBoolean(REAL_MONEY, false), true, enabled -> setBoolean(REAL_MONEY, enabled, false));
        toggle(group, "hidden", "藏起全部金额", "所有页面的金额都换成 ••••，给别人看手机时用。概览「本月支出」旁边的眼睛也能一键开关",
                prefs.getBoolean(HIDE_AMOUNTS, false), true, enabled -> setBoolean(HIDE_AMOUNTS, enabled, false));
        toggle(group, "film", "卡片保护膜", "钱包与概览里的账户卡片默认贴膜遮挡余额，从右侧拉耳横撕或斜撕即可查看；中途松手会弹回",
                prefs.getBoolean(FILM_ENABLED, true), true, enabled -> setBoolean(FILM_ENABLED, enabled, false));
        if (!DemoMode.enabled(host)) toggle(group, "weather", "日历天气效果", "根据当前城市实时天气变化日历天光与水池动效；只用系统定位或手动选择的城市",
                prefs.getBoolean(WEATHER_ENABLED, true), true, enabled -> setBoolean(WEATHER_ENABLED, enabled, false));
    }

    private void showExperience() {
        LinearLayout group = card(20);
        toggle(group, "back", "预测性返回", Build.VERSION.SDK_INT >= 34
                        ? "从屏幕侧边向内拖动，按住可完整预览上一页。松手返回，往回滑可取消。需开启系统手势导航。"
                        : "Android 14 及以上支持侧滑预览上一页。当前系统使用普通返回。",
                prefs.getBoolean(PREDICTIVE_BACK, true), Build.VERSION.SDK_INT >= 34,
                enabled -> setBoolean(PREDICTIVE_BACK, enabled, false));
        toggle(group, "device", "震动反馈", "拨动刻度尺、按记账键盘、盖章时的轻震",
                prefs.getBoolean(VIBRATION, true), true, enabled -> setBoolean(VIBRATION, enabled, false));
    }

    private void showReminders() {
        LinearLayout group = card(20);
        String appName = host.getString(R.string.app_name);
        boolean allowed = reminderAllowed();
        boolean enabled = LedgerReminders.enabled(host);
        String description = allowed ? "到期前按各账单的设置发送提醒"
                : "请允许「" + appName + "」发送通知，以便收到到期提醒";
        toggle(group, "bell", "账单到期提醒", description, enabled, true,
                checked -> setBoolean(REMINDER_ENABLED, checked, true));
        if (!allowed) {
            link(group, "warning", "去打开通知权限", "系统设置 › " + appName + " › 通知 › 允许通知",
                    "", action(Action.REMINDER_PERMISSION), ORANGE);
        }
        if (allowed && enabled && !LedgerReminders.exactAlarmsAllowed(host)) {
            link(group, "clock", "允许准时提醒", "允许系统闹钟和提醒，未允许时仍会发送普通提醒",
                    "去打开", action(Action.REMINDER_EXACT_PERMISSION));
        }
        link(group, "clock", "提醒时间", "", value("reminder_time", LedgerReminders.timeLabel(host)),
                action(Action.REMINDER_TIME));
        int days = LedgerReminders.defaultDays(host);
        link(group, "calendar", "新加的账单默认", "每个账单可以在编辑页单独改",
                value("reminder_default_days", LedgerReminders.daysLabel(days)),
                this::showDefaultReminder);
        link(group, "send", "发一条试试", "马上收到下一条提醒的样子；收不到的话检查手机的通知和后台设置",
                "", action(Action.REMINDER_TEST));
    }

    private void showDefaultReminder() {
        LinearLayout choices = vertical();
        padding(choices, 12, 0, 12, 12);
        TextView help = text("已经有的账单不变，每个账单也可以在编辑页单独改", 13, muted, REGULAR);
        help.setLineSpacing(dp(2), 1);
        padding(help, 16, 0, 16, 8);
        add(choices, help, 0);
        Dialog sheet = settingsSheet("新加的账单默认", choices, true, 9f / 16f);
        int selected = LedgerReminders.defaultDays(host);
        for (int days : new int[]{-1, 0, 1, 3, 7}) {
            addSheetChoice(choices, LedgerReminders.daysLabel(days), "", days == selected, () -> {
                if (days != selected) {
                    LedgerReminders.setDefaultDays(host, days);
                    build();
                }
                sheet.dismiss();
            });
        }
        sheet.show();
    }

    private void showAbout() {
        ImageView logo = new ImageView(host);
        logo.setImageResource(R.drawable.app_icon);
        logo.setBackground(round(Color.WHITE, 20));
        logo.setClipToOutline(true);
        logo.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(88), dp(88));
        size.gravity = Gravity.CENTER_HORIZONTAL;
        size.topMargin = dp(32);
        parent.addView(logo, size);
        TextView brand = text(host.getString(R.string.app_name), 24, ink, BOLD);
        brand.setGravity(Gravity.CENTER);
        add(parent, brand, 12);
        TextView release = text("版本 " + value("version", "未知"), 14, muted, REGULAR);
        release.setGravity(Gravity.CENTER);
        add(parent, release, 4);

        LinearLayout group = card(32);
        link(group, "history", "更新记录", "", "", () -> open.accept(Page.CHANGELOG));
        link(group, "download", "查看更新", "", "GitHub", this::openLatestRelease);
        link(group, "info", "第三方许可", "", "", () -> open.accept(Page.LICENSES));
    }

    private void showChangelog() {
        try (InputStream stream = host.getAssets().open("changelog.json")) {
            JSONArray entries = new JSONArray(ExchangeRates.readBody(stream, 1024 * 1024));
            JSONObject latest = entries.getJSONObject(0);
            int accent = dark ? 0xff8bbcff : 0xff1262c6;
            LinearLayout currentRelease = card(20);
            padding(currentRelease, 18, 17, 18, 19);
            LinearLayout header = horizontal();
            header.addView(text(latest.getString("version"), 23, ink, BOLD));
            TextView label = text("当前版本", 12, accent, MEDIUM);
            label.setBackground(round(dark ? 0xff203452 : 0xffe7f1ff, 9));
            padding(label, 8, 3, 8, 3);
            LinearLayout.LayoutParams badge = new LinearLayout.LayoutParams(-2, -2);
            badge.setMarginStart(dp(9));
            header.addView(label, badge);
            TextView date = text(latest.getString("date").replace('-', '.'), 13, muted, REGULAR);
            add(currentRelease, header, 0);
            if (host.getResources().getConfiguration().fontScale > 1.3f) {
                add(currentRelease, date, 6);
            } else {
                date.setGravity(Gravity.END);
                header.addView(date, new LinearLayout.LayoutParams(0, -2, 1));
            }
            add(currentRelease, text(latest.getString("title"), 18, ink, BOLD), 14);
            addChanges(currentRelease, latest.getJSONArray("changes"), accent);

            if (entries.length() == 1) return;
            TextView section = text("历史版本", 14, muted, MEDIUM);
            padding(section, 12, 0, 0, 0);
            add(parent, section, 22);
            LinearLayout history = card(9);
            for (int i = 1; i < entries.length(); i++) {
                addPastRelease(history, entries.getJSONObject(i));
            }
        } catch (IOException | JSONException error) {
            add(parent, text("暂时无法读取更新记录", 15, muted, REGULAR), 20);
        }
    }

    private void addChanges(LinearLayout content, JSONArray changes, int color) {
        for (int i = 0; i < changes.length(); i++) {
            LinearLayout row = horizontal();
            row.setGravity(Gravity.TOP);
            TextView change = text(changes.optString(i), 15, ink, REGULAR);
            View dot = new View(host);
            dot.setBackground(round(color, 3));
            LinearLayout.LayoutParams point = new LinearLayout.LayoutParams(dp(5), dp(5));
            point.topMargin = (change.getLineHeight() - point.height) / 2;
            point.setMarginEnd(dp(10));
            row.addView(dot, point);
            change.setLineSpacing(dp(3), 1f);
            row.addView(change, new LinearLayout.LayoutParams(0, -2, 1));
            add(content, row, 10);
        }
    }

    private void addPastRelease(LinearLayout history, JSONObject entry) throws JSONException {
        String version = entry.getString("version");
        String title = entry.getString("title");
        String date = entry.getString("date").replace('-', '.');
        JSONArray changes = entry.getJSONArray("changes");
        LinearLayout header = horizontal();
        header.setBackground(ripple());
        header.setMinimumHeight(dp(58));
        padding(header, 18, 12, 18, 12);
        TextView number = text(version, 15, muted, MEDIUM);
        number.setMinWidth(dp(62));
        header.addView(number);
        TextView heading = text(title, 16, ink, MEDIUM);
        padding(heading, 6, 0, 8, 0);
        header.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
        Icon arrow = new Icon("next", faded);
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        arrow.setRotation(90);
        header.addView(arrow, new LinearLayout.LayoutParams(dp(15), dp(15)));
        add(history, header, 0);

        LinearLayout details = vertical();
        padding(details, 18, 0, 18, 18);
        details.setVisibility(View.GONE);
        add(history, details, 0);
        String description = version + "，" + title;
        header.setContentDescription(description + "，展开");
        header.setOnClickListener(view -> {
            boolean expand = details.getVisibility() != View.VISIBLE;
            if (expand && details.getChildCount() == 0) {
                add(details, text(date, 13, muted, REGULAR), 0);
                addChanges(details, changes, faded);
            }
            if (expand) {
                details.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                            int oldLeft, int oldTop, int oldRight, int oldBottom) {
                        v.removeOnLayoutChangeListener(this);
                        v.requestRectangleOnScreen(new Rect(0, 0, r - l, b - t));
                    }
                });
            }
            details.setVisibility(expand ? View.VISIBLE : View.GONE);
            arrow.animate().rotation(expand ? 270 : 90).setDuration(180).start();
            header.setContentDescription(description + (expand ? "，收起" : "，展开"));
        });
    }

    private void openLatestRelease() {
        Uri latest = Uri.parse("https://github.com/chenkkano-sketch/shizhang/releases/latest");
        try {
            host.startActivity(new Intent(Intent.ACTION_VIEW, latest).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            toast("无法打开 GitHub 发布页，请检查浏览器设置");
        }
    }

    private void showLicenses() {
        LinearLayout group = card(20);
        link(group, "", "MiSans", "", "字体声明", () -> showLicenseAsset("MiSans", "MiSans-NOTICE.txt"));
        link(group, "", "Nunito", "", "OFL", () -> showLicenseAsset("Nunito", "Nunito-OFL.txt"));
        link(group, "", "Tabler Icons", "", "MIT", () -> showLicenseAsset("Tabler Icons", "Tabler-MIT.txt"));
        TextView credits = text("卡面参考银行公开展示的主题重新绘制。商家、银行、支付平台与卡组织图标来自各自官网、App Store 和 Wikimedia Commons 等公开渠道。商标归各权利人所有，卡面装饰仅供个人使用。", 13, muted, REGULAR);
        credits.setLineSpacing(dp(3), 1);
        padding(credits, 14, 0, 14, 0);
        add(parent, credits, 14);
    }

    private void showLicenseAsset(String title, String filename) {
        LinearLayout content = vertical();
        padding(content, 16, 16, 16, 24);
        try (InputStream stream = host.getAssets().open("licenses/" + filename)) {
            TextView notice = text(ExchangeRates.readBody(stream, 128 * 1024), 14, ink, REGULAR);
            notice.setLineSpacing(dp(2), 1);
            notice.setTextIsSelectable(true);
            Linkify.addLinks(notice, Linkify.WEB_URLS);
            add(content, notice, 0);
            licensePage(title, content);
        } catch (IOException error) {
            toast("暂时无法读取许可文件");
        }
    }

    private void licensePage(String title, LinearLayout content) {
        Dialog dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout screen = vertical();
        screen.setBackgroundColor(panel);
        LinearLayout header = horizontal();
        Icon back = new Icon("back", ink);
        back.setContentDescription("返回");
        back.setOnClickListener(view -> dialog.dismiss());
        header.addView(back, new LinearLayout.LayoutParams(dp(56), -1));
        TextView heading = text(title, 20, ink, REGULAR);
        LinearLayout.LayoutParams headingSize = new LinearLayout.LayoutParams(0, -2, 1);
        headingSize.setMarginStart(dp(16));
        header.addView(heading, headingSize);
        screen.addView(header, new LinearLayout.LayoutParams(-1, dp(56)));
        ScrollView scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        screen.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(screen);
        DialogMotion.page(dialog, screen);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(-1, -1);
            window.setStatusBarColor(panel);
            window.setNavigationBarColor(panel);
            if (Build.VERSION.SDK_INT >= 30 && window.getInsetsController() != null) {
                int appearance = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                window.getInsetsController().setSystemBarsAppearance(dark ? 0 : appearance, appearance);
            }
        }
    }

    private void chooseBase() {
        BaseCurrencySheet.show(host, base(), code -> setString(BASE_CURRENCY, code));
    }

    private void chooseProvider(AiGateway.Config config) {
        LinearLayout choices = vertical();
        padding(choices, 12, 2, 12, 20);
        Dialog sheet = settingsSheet("选择 AI 服务商", choices, true);
        for (String provider : new String[]{"deepseek", "gemini", "openai"}) {
            boolean selected = provider.equals(config.provider);
            addSheetChoice(choices, providerName(provider), providerSubtitle(provider), selected, () -> {
                sheet.dismiss();
                if (!selected) {
                    AiGateway.select(host, provider);
                    build();
                }
            });
        }
        sheet.show();
    }

    private Dialog settingsSheet(String title, LinearLayout content, boolean showTitle) {
        return settingsSheet(title, content, showTitle, 1f);
    }

    private Dialog settingsSheet(String title, LinearLayout content, boolean showTitle, float maxFraction) {
        LinearLayout sheet = vertical();
        Dialog dialog = new Dialog(host, android.R.style.Theme_Material_Light_NoActionBar) {
            private boolean closing;

            @Override public void dismiss() {
                if (!isShowing() || closing) return;
                closing = true;
                if (host.isFinishing() || !sheet.isAttachedToWindow()) {
                    super.dismiss();
                    return;
                }
                sheet.animate().translationY(sheet.getHeight()).setDuration(210)
                        .setInterpolator(new PathInterpolator(.32f, 0f, .68f, .72f))
                        .withEndAction(() -> super.dismiss()).start();
            }
        };
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        FrameLayout stage = new FrameLayout(host);
        stage.setOnClickListener(view -> dialog.dismiss());
        sheet.setClickable(true);
        GradientDrawable surface = round(panel, 0);
        float corner = dp(31);
        surface.setCornerRadii(new float[]{corner, corner, corner, corner, 0, 0, 0, 0});
        sheet.setBackground(surface);
        if (Build.VERSION.SDK_INT >= 28) sheet.setAccessibilityPaneTitle(title);
        stage.addView(sheet, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        FrameLayout gripArea = new FrameLayout(host);
        View grip = new View(host);
        grip.setBackground(round(muted, 3));
        FrameLayout.LayoutParams gripSize = new FrameLayout.LayoutParams(dp(32), dp(4), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        gripSize.topMargin = dp(22);
        gripArea.addView(grip, gripSize);
        sheet.addView(gripArea, new LinearLayout.LayoutParams(-1, dp(48)));
        gripArea.setContentDescription("关闭" + title);
        gripArea.setOnClickListener(view -> dialog.dismiss());
        gripArea.setOnTouchListener(new View.OnTouchListener() {
            private float down;

            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    down = event.getRawY();
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    sheet.setTranslationY(Math.max(0, event.getRawY() - down));
                    return true;
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP && sheet.getTranslationY() > dp(44)) {
                    dialog.dismiss();
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP && sheet.getTranslationY() < dp(4)) {
                    view.performClick();
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    sheet.animate().translationY(0).setDuration(190).start();
                }
                return true;
            }
        });

        if (showTitle) {
            TextView caption = text(title, 18, ink, BLACK);
            caption.setGravity(Gravity.CENTER);
            sheet.addView(caption, new LinearLayout.LayoutParams(-1, dp(24)));
        }
        ScrollView scroll = new ScrollView(host);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipToPadding(false);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        add(sheet, scroll, showTitle ? 8 : 0);
        if (maxFraction < 1f) {
            scroll.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int maxHeight = Math.round(stage.getHeight() * maxFraction) - top - sheet.getPaddingBottom();
                if (maxHeight > 0 && bottom - top > maxHeight) {
                    view.getLayoutParams().height = maxHeight;
                    view.requestLayout();
                }
            });
        }
        sheet.setFocusableInTouchMode(true);
        sheet.requestFocus();
        stage.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = Build.VERSION.SDK_INT >= 30 ? insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                    : insets.getSystemWindowInsetBottom();
            int keyboard = Build.VERSION.SDK_INT >= 30 ? insets.getInsets(WindowInsets.Type.ime()).bottom : 0;
            stage.setPadding(0, 0, 0, keyboard);
            sheet.setPadding(0, 0, 0, keyboard == 0 ? bottom : 0);
            return insets;
        });
        dialog.setContentView(stage);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setWindowAnimations(0);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.32f);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
                    | (Build.VERSION.SDK_INT >= 30 ? WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
                    : WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE));
            if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
            dialog.setOnShowListener(ignored -> {
                window.setLayout(-1, -1);
                if (Build.VERSION.SDK_INT >= 30 && window.getInsetsController() != null) {
                    window.getInsetsController().setSystemBarsAppearance(dark ? 0 : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
                }
                sheet.setTranslationY(host.getResources().getDisplayMetrics().heightPixels);
                sheet.animate().translationY(0).setDuration(340)
                        .setInterpolator(new PathInterpolator(.18f, .86f, .27f, 1f)).start();
            });
        }
        return dialog;
    }

    private void addSheetChoice(LinearLayout choices, String title, String detail, boolean selected, Runnable choose) {
        LinearLayout row = horizontal();
        padding(row, 16, 10, 18, 10);
        row.setMinimumHeight(dp(detail.isEmpty() ? 54 : 70));
        int fill = selected ? ThemeColors.surface(host, 0xffefeff2) : Color.TRANSPARENT;
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x22ffffff : 0x15000000),
                round(fill, 18), round(Color.WHITE, 18)));
        row.setSelected(selected);
        row.setOnClickListener(view -> choose.run());
        LinearLayout copy = vertical();
        copy.addView(text(title, detail.isEmpty() ? 16 : 19, ink, BOLD));
        if (!detail.isEmpty()) {
            TextView subtitle = text(detail, 14, muted, REGULAR);
            subtitle.setLineSpacing(dp(2), 1);
            add(copy, subtitle, 2);
        }
        row.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
        if (selected) {
            View tick = new View(host) {
                private final Paint mark = new Paint(Paint.ANTI_ALIAS_FLAG);

                @Override protected void onDraw(Canvas canvas) {
                    TransactionEditor.drawGlyph(canvas, "check", mark, ThemeColors.text(host, 0xff0966e9),
                            0, 0, getWidth());
                }
            };
            tick.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(dp(23), dp(23));
            size.setMarginStart(dp(13));
            size.setMarginEnd(dp(5));
            row.addView(tick, size);
        }
        add(choices, row, 2);
    }

    private void chooseModel(AiGateway.Config config) {
        String[][] models = modelChoices(config.provider);
        if (models.length == 0) {
            chooseCustomModel(config);
            return;
        }
        LinearLayout choices = vertical();
        padding(choices, 12, 0, 12, 14);
        boolean deepSeek = config.provider.equals("deepseek");
        Dialog sheet = settingsSheet(deepSeek ? "选 DeepSeek 模型" : "选模型", choices, true);
        boolean knownModel = false;
        for (String[] model : models) {
            boolean selected = model[0].equals(config.model);
            knownModel |= selected;
            addSheetChoice(choices, model[1], model[2], selected, () -> {
                if (selected || saveAi(config.provider, model[0], config.endpoint, "")) sheet.dismiss();
            });
        }
        if (!knownModel) {
            addSheetChoice(choices, config.model, "当前自定义模型", true, () -> {
                sheet.dismiss();
                chooseCustomModel(config);
            });
        }
        TextView footer = text(deepSeek ? "DeepSeek 官方模型" : "最新的 6 个，新的在前", 13, muted, REGULAR);
        padding(footer, 16, 0, 16, 0);
        add(choices, footer, 14);
        sheet.show();
    }

    private static String[][] modelChoices(String provider) {
        if (provider.equals("gemini")) return GEMINI_MODELS;
        if (provider.equals("deepseek")) return DEEPSEEK_MODELS;
        return new String[0][];
    }

    private void chooseCustomModel(AiGateway.Config config) {
        LinearLayout body = vertical();
        padding(body, 14, 4, 14, 14);
        Dialog sheet = settingsSheet("选模型", body, true);
        LinearLayout row = horizontal();
        EditText model = aiField("模型 ID", config.model,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 160);
        padding(model, 18, 0, 18, 0);
        model.setBackground(round(ThemeColors.surface(host, 0xffefeff2), 15));
        row.addView(model, new LinearLayout.LayoutParams(0, dp(48), 1));
        TextView use = text("使用", 16, dark ? 0xff18181b : Color.WHITE, BLACK);
        use.setGravity(Gravity.CENTER);
        use.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x22000000 : 0x33ffffff),
                round(ink, 14), round(ink, 14)));
        LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(dp(62), dp(44));
        action.setMarginStart(dp(8));
        row.addView(use, action);
        add(body, row, 0);
        use.setOnClickListener(view -> {
            if (saveAi(config.provider, model.getText().toString().trim(), config.endpoint, "")) sheet.dismiss();
        });
        TextView note = text("可直接输入任意模型 ID，或填好 Key 后自动拉取", 13, muted, REGULAR);
        padding(note, 16, 0, 16, 0);
        add(body, note, 10);
        sheet.show();
        if (networkAllowed()) AiGateway.compatibleModels(host, config, models -> {
            if (!sheet.isShowing() || models.isEmpty()) return;
            for (String id : models) {
                addSheetChoice(body, id, "", id.equals(config.model), () -> {
                    if (saveAi(config.provider, id, config.endpoint, "")) sheet.dismiss();
                });
            }
        });
    }

    private void editAiKey(AiGateway.Config config) {
        String provider = providerName(config.provider);
        boolean compatible = config.provider.equals("openai");
        String title = "接入 " + provider;
        LinearLayout body = vertical();
        padding(body, 20, 0, 20, 16);
        Dialog sheet = settingsSheet(title, body, false);
        Window window = sheet.getWindow();
        if (window != null) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE);

        LinearLayout header = horizontal();
        Icon spark = new Icon("spark", dark ? 0xffa3adff : 0xff5066e9);
        spark.setBackground(round(dark ? 0xff292c4d : 0xffeceefd, 14));
        spark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(spark, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout.LayoutParams caption = new LinearLayout.LayoutParams(0, -2, 1);
        caption.setMarginStart(dp(12));
        header.addView(text(title, 23, ink, BLACK), caption);
        add(body, header, 0);

        String instructions;
        if (compatible) {
            instructions = "支持任何 OpenAI 兼容接口（通义千问、Kimi、智谱、硅基流动、豆包、中转站等）。"
                    + "可先点一键预设，再填 API key；key 只存在本机私有目录。";
        } else {
            instructions = (config.provider.equals("gemini")
                    ? "在 Google AI Studio（aistudio.google.com）创建 API key，复制后粘贴到这里。"
                    : "在 DeepSeek 开放平台创建 API key，复制后粘贴到这里。");
            instructions += "key 只存在这台手机的私有目录里，不会进导出的数据，也不会被系统备份到云端。";
        }
        TextView guide = text(instructions, 15, muted, REGULAR);
        guide.setLineSpacing(dp(4), 1);
        add(body, guide, 13);

        String defaultEndpoint = AiGateway.defaultEndpoint(config.provider);
        EditText endpoint = aiField(defaultEndpoint, !compatible && config.endpoint.equals(defaultEndpoint) ? "" : config.endpoint,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, 512);
        EditText model = aiField("模型 ID", config.model, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 160);
        EditText alias = aiField("别名（选填）", config.alias, InputType.TYPE_CLASS_TEXT, 48);
        if (compatible) addOpenAiPresets(body, endpoint, model, config.endpoint);

        LinearLayout inputRow = horizontal();
        padding(inputRow, 19, 0, 7, 0);
        inputRow.setBackground(round(ThemeColors.surface(host, 0xffefeff2), 16));
        EditText key = aiField(config.keyPresent ? "已保存，留空则保留" : compatible ? "sk-..." : "API key", "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, 1024);
        key.setSaveEnabled(false);
        inputRow.addView(key, new LinearLayout.LayoutParams(0, -1, 1));
        Icon eye = new Icon("ai-eye", muted);
        eye.setContentDescription("显示 API Key");
        eye.setOnClickListener(view -> {
            boolean masked = key.getTransformationMethod() != null;
            key.setTransformationMethod(masked ? null : PasswordTransformationMethod.getInstance());
            key.setSelection(key.length());
            eye.setSelected(masked);
            eye.setContentDescription(masked ? "隐藏 API Key" : "显示 API Key");
        });
        inputRow.addView(eye, new LinearLayout.LayoutParams(dp(48), dp(48)));
        Icon paste = new Icon("ai-clipboard", muted);
        paste.setContentDescription("粘贴 API Key");
        paste.setOnClickListener(view -> {
            ClipboardManager clipboard = host.getSystemService(ClipboardManager.class);
            ClipData clip = clipboard == null ? null : clipboard.getPrimaryClip();
            CharSequence value = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
            if (value == null || value.length() == 0) toast("剪贴板没有文本");
            else {
                key.setText(value.toString().trim());
                key.setSelection(key.length());
            }
        });
        inputRow.addView(paste, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout.LayoutParams box = new LinearLayout.LayoutParams(-1, dp(53));
        box.topMargin = dp(compatible ? 14 : 17);
        body.addView(inputRow, box);
        FieldError keyError = new FieldError(body, key);

        if (compatible) {
            EditText[] fields = {endpoint, model, alias};
            for (EditText field : fields) {
                padding(field, 20, 0, 20, 0);
                field.setBackground(round(ThemeColors.surface(host, 0xffefeff2), 16));
            }
            LinearLayout.LayoutParams address = new LinearLayout.LayoutParams(-1, dp(52));
            address.topMargin = dp(10);
            body.addView(endpoint, address);
            LinearLayout modelRow = horizontal();
            modelRow.addView(model, new LinearLayout.LayoutParams(0, -1, 3));
            LinearLayout.LayoutParams aliasSize = new LinearLayout.LayoutParams(0, -1, 2);
            aliasSize.setMarginStart(dp(8));
            modelRow.addView(alias, aliasSize);
            LinearLayout.LayoutParams modelSize = new LinearLayout.LayoutParams(-1, dp(52));
            modelSize.topMargin = dp(10);
            body.addView(modelRow, modelSize);
        } else addAdvancedAiEndpoint(body, endpoint);

        TextView save = text("保存并测试", 17, dark ? 0xff18181b : Color.WHITE, BLACK);
        save.setGravity(Gravity.CENTER);
        save.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x22000000 : 0x33ffffff),
                round(ink, 28), round(ink, 28)));
        LinearLayout.LayoutParams saveSize = new LinearLayout.LayoutParams(-1, dp(52));
        saveSize.topMargin = dp(18);
        body.addView(save, saveSize);
        save.setOnClickListener(view -> {
            String value = key.getText().toString().trim();
            String url = endpoint.getText().toString().trim();
            String host = Uri.parse(url.isEmpty() ? defaultEndpoint : url).getAuthority();
            String previousHost = Uri.parse(config.endpoint).getAuthority();
            if (value.isEmpty() && (!config.keyPresent || host == null || !host.equalsIgnoreCase(previousHost))) {
                keyError.show(config.keyPresent ? "更换接口后请填写对应的 API Key" : "请先填写 API Key");
                return;
            }
            if (!saveAi(config.provider, model.getText().toString(), url, value,
                    compatible ? alias.getText().toString() : null)) return;
            sheet.dismiss();
            if (networkAllowed()) actions.accept(Action.TEST_AI, "");
            else toast("已保存 API Key。开启联网后可测试连接。");
        });
        if (config.keyPresent) {
            TextView clear = text("清除 API Key", 14, RED, MEDIUM);
            clear.setGravity(Gravity.CENTER);
            add(body, clear, 12);
            clear.setOnClickListener(view -> {
                try {
                    AiGateway.clear(host);
                    prefs.edit().putBoolean(AI_ONLINE, false).apply();
                    sheet.dismiss();
                    build();
                } catch (IllegalArgumentException error) {
                    toast(error.getMessage());
                }
            });
        }
        sheet.show();
    }

    private void addAdvancedAiEndpoint(LinearLayout body, EditText endpoint) {
        LinearLayout advanced = horizontal();
        TextView advancedTitle = text("接口地址（用中转时才改）", 14, muted, MEDIUM);
        advanced.addView(advancedTitle);
        Icon expand = new Icon("ai-expand", muted);
        expand.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        advanced.addView(expand, new LinearLayout.LayoutParams(dp(28), dp(24)));
        LinearLayout.LayoutParams advancedSize = new LinearLayout.LayoutParams(-1, dp(35));
        advancedSize.topMargin = dp(6);
        body.addView(advanced, advancedSize);
        padding(endpoint, 14, 0, 14, 0);
        endpoint.setBackground(round(ThemeColors.surface(host, 0xffefeff2), 15));
        endpoint.setVisibility(View.GONE);
        body.addView(endpoint, new LinearLayout.LayoutParams(-1, dp(50)));
        advanced.setOnClickListener(view -> {
            boolean expanded = endpoint.getVisibility() == View.VISIBLE;
            endpoint.setVisibility(expanded ? View.GONE : View.VISIBLE);
            expand.animate().rotation(expanded ? 0 : 180).setDuration(200).start();
        });
    }

    private void addOpenAiPresets(LinearLayout body, EditText endpoint, EditText model, String savedEndpoint) {
        add(body, text("常用平台一键预设", 13, muted, BOLD), 13);
        TextView[] chips = new TextView[OPENAI_PRESETS.length];
        for (int start = 0; start < OPENAI_PRESETS.length; start += 4) {
            LinearLayout row = horizontal();
            for (int index = start; index < Math.min(start + 4, OPENAI_PRESETS.length); index++) {
                String[] preset = OPENAI_PRESETS[index];
                TextView chip = text(preset[0], 14, ink, MEDIUM);
                chip.setGravity(Gravity.CENTER);
                padding(chip, 11, 0, 11, 0);
                LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-2, dp(33));
                if (index > start) size.setMarginStart(dp(8));
                row.addView(chip, size);
                chips[index] = chip;
                styleAiPreset(chip, preset[1].equals(savedEndpoint));
                chip.setOnClickListener(view -> {
                    endpoint.setText(preset[1]);
                    model.setText(preset[2]);
                    for (TextView item : chips) styleAiPreset(item, item == chip);
                });
            }
            HorizontalScrollView strip = new HorizontalScrollView(host);
            strip.setHorizontalScrollBarEnabled(false);
            strip.setOverScrollMode(View.OVER_SCROLL_NEVER);
            strip.addView(row, new HorizontalScrollView.LayoutParams(-2, -2));
            add(body, strip, 8);
        }
    }

    private void styleAiPreset(TextView chip, boolean selected) {
        int fill = selected ? ink : ThemeColors.surface(host, 0xffefeff2);
        chip.setTextColor(selected ? (dark ? 0xff18181b : Color.WHITE) : ink);
        chip.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x22ffffff : 0x15000000),
                round(fill, 18), round(fill, 18)));
        chip.setSelected(selected);
    }

    private EditText aiField(String hint, String value, int type, int maxLength) {
        EditText input = new EditText(host);
        input.setSingleLine();
        input.setInputType(type);
        input.setTextSize(16);
        input.setTextColor(ink);
        input.setHintTextColor(faded);
        input.setTypeface(ReferenceAssets.text(host, 400));
        input.setIncludeFontPadding(false);
        input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        input.setBackgroundColor(Color.TRANSPARENT);
        padding(input, 0, 0, 0, 0);
        input.setHint(hint);
        input.setText(value);
        return input;
    }

    private boolean saveAi(String provider, String model, String endpoint, String key) {
        return saveAi(provider, model, endpoint, key, null);
    }

    private boolean saveAi(String provider, String model, String endpoint, String key, String alias) {
        try {
            AiGateway.save(host, provider, model, endpoint, key, alias);
            build();
            return true;
        } catch (Exception error) {
            String message = error instanceof IllegalArgumentException ? error.getMessage() : "暂时无法保存 AI 助手配置";
            toast(message == null || message.isEmpty() ? "暂时无法保存 AI 助手配置" : message);
            return false;
        }
    }

    private static String providerName(String provider) {
        int index = Arrays.asList(PROVIDERS).indexOf(provider);
        return PROVIDER_NAMES[Math.max(0, index)];
    }

    private static String providerSubtitle(String provider) {
        if (provider.equals("deepseek")) return "国内直连、无需代理，支持查账工具调用与深度思考";
        if (provider.equals("openai")) return "支持通义千问、Kimi、智谱、硅基流动、豆包或自定义中转";
        return "Google 官方模型，适合多轮查账（需能访问 Google 或用中转）";
    }

    private String themeLabel() {
        return THEME_LABELS[Math.max(0, Arrays.asList(THEMES).indexOf(prefs.getString(THEME, THEMES[0])))];
    }

    private String base() { return prefs.getString(BASE_CURRENCY, "CNY"); }

    private static String currencyName(String code) {
        int found = Arrays.asList(FIAT_CODES).indexOf(code);
        return found < 0 ? code : FIAT_NAMES[found];
    }

    private boolean networkAllowed() { return prefs.getBoolean(NETWORK_ENABLED, false); }

    private boolean reminderAllowed() {
        return Boolean.parseBoolean(value("reminder_allowed", Boolean.toString(LedgerReminders.notificationsAllowed(host))));
    }

    private void setBoolean(String key, boolean value, boolean refresh) {
        prefs.edit().putBoolean(key, value).apply();
        if (refresh) build();
        actions.accept(Action.PREFERENCE_CHANGED, key);
    }

    private void setString(String key, String value) {
        prefs.edit().putString(key, value).apply();
        build();
        actions.accept(Action.PREFERENCE_CHANGED, key);
    }

    private String value(String key, String fallback) {
        String value = values.apply(key);
        return value == null || value.isEmpty() ? fallback : value;
    }

    private Runnable action(Action action) { return () -> actions.accept(action, ""); }

    private void toast(String message) { Toast.makeText(host, message, Toast.LENGTH_LONG).show(); }

    private LinearLayout card(int margin) {
        LinearLayout content = vertical();
        content.setBackground(round(panel, 22));
        content.setClipToOutline(true);
        add(parent, content, margin);
        return content;
    }

    private void link(LinearLayout group, String mark, String title, String detail, String value, Runnable click) {
        link(group, mark, title, detail, value, click, ink);
    }

    private void link(LinearLayout group, String mark, String title, String detail, String value, Runnable click, int color) {
        line(group, mark, title, detail, value, null, click, true, color, false);
    }

    private void toggle(LinearLayout group, String mark, String title, String detail, boolean checked,
            boolean enabled, Consumer<Boolean> update) {
        LedgerSwitch control = new LedgerSwitch(host, checked, enabled);
        control.setContentDescription(title);
        if (enabled) control.setOnClickListener(view -> {
            boolean next = !control.isChecked();
            control.setChecked(next);
            update.accept(next);
        });
        line(group, mark, title, detail, "", control, enabled ? control::performClick : null,
                false, enabled ? ink : faded, !enabled);
    }

    private void line(LinearLayout group, String icon, String title, String detail, String value, LedgerSwitch toggle,
            Runnable click, boolean chevron, int foreground, boolean inactive) {
        LinearLayout item = horizontal();
        item.setMinimumHeight(dp(detail.isEmpty() ? 56 : 57));
        boolean compact = current == Page.ROOT || current == Page.DATA || current == Page.NETWORK
                || current == Page.EXCHANGE || current == Page.ABOUT || current == Page.REMINDERS
                || current == Page.EXPERIENCE || current == Page.AUTO_BOOKING || current == Page.STABILITY;
        padding(item, 16, 10, current == Page.LEDGER || toggle == null && !chevron ? 16 : 28, compact ? 8 : 10);
        if (click != null) {
            item.setBackground(ripple());
            item.setOnClickListener(view -> click.run());
        }
        if (!icon.isEmpty()) {
            Icon image = new Icon(icon, foreground);
            image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            item.addView(image, new LinearLayout.LayoutParams(dp(24), dp(24)));
        }
        LinearLayout copy = vertical();
        TextView heading = text(title, 16, foreground, MEDIUM);
        if (compact) heading.setTypeface(ReferenceAssets.text(host, 500));
        heading.setLineSpacing(dp(2), 1f);
        copy.addView(heading);
        if (!detail.isEmpty()) {
            TextView subline = text(detail, 13, muted, REGULAR);
            subline.setLineSpacing(dp(compact ? .5f : 2), 1f);
            add(copy, subline, compact ? 1 : 2);
        }
        LinearLayout.LayoutParams middle = new LinearLayout.LayoutParams(0, -2, 1);
        if (!icon.isEmpty()) middle.setMarginStart(dp(16));
        if (toggle != null || chevron || !value.isEmpty()) middle.setMarginEnd(dp(toggle == null ? 7 : 20));
        item.addView(copy, middle);
        if (toggle != null) {
            item.addView(toggle, new LinearLayout.LayoutParams(dp(52), dp(32)));
        } else if (!value.isEmpty()) {
            TextView amount = text(value, 15, inactive ? faded : ink, icon.isEmpty() && current == Page.EXCHANGE ? MEDIUM : BOLD);
            if (current == Page.LEDGER || current == Page.ABOUT || current == Page.LICENSES) {
                amount.setTextColor(muted);
                amount.setTypeface(ReferenceAssets.text(host, 500));
            }
            amount.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            amount.setMaxWidth(dp(108));
            amount.setMaxLines(2);
            item.addView(amount, new LinearLayout.LayoutParams(-2, -2));
        }
        if (chevron) {
            Icon arrow = new Icon("next", faded);
            arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(dp(14), dp(20));
            if (!value.isEmpty()) right.setMarginStart(dp(5));
            item.addView(arrow, right);
        }
        add(group, item, 0);
    }

    private TextView text(String content, int size, int color, Typeface type) {
        TextView view = new TextView(host);
        view.setText(ThemeColors.mask(host, content));
        view.setTextColor(color);
        view.setTextSize(size);
        view.setIncludeFontPadding(false);
        // This compile-time constant is also the simple break strategy on Android 8 and 9.
        view.setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE);
        int weight = type == BLACK || type == BOLD ? 700 : type == MEDIUM ? 600 : 400;
        view.setTypeface(ReferenceAssets.text(host, weight));
        return view;
    }

    private GradientDrawable round(int color, float radius) {
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(color);
        fill.setCornerRadius(dp(radius));
        return fill;
    }

    private RippleDrawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x1cffffff : 0x19000000), null, round(Color.WHITE, 0));
    }

    private LinearLayout vertical() {
        LinearLayout layout = new LinearLayout(host);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(host);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setClipToPadding(false);
        layout.setClipChildren(false);
        return layout;
    }

    private void add(LinearLayout parent, View child, int margin) {
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(-1, -2);
        size.topMargin = dp(margin);
        parent.addView(child, size);
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private int dp(float value) {
        return Math.round(host.getResources().getDisplayMetrics().density * value);
    }

    private final class Radio extends View {
        private final boolean selected;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tick = new Path();

        Radio(boolean selected) {
            super(host);
            this.selected = selected;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float max = Math.min(getWidth(), getHeight());
            float radius = max * .45f;
            float x = getWidth() / 2f;
            float y = getHeight() / 2f;
            paint.setColor(selected ? ink : faded);
            paint.setStyle(selected ? Paint.Style.FILL : Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1.6f));
            canvas.drawCircle(x, y, radius, paint);
            if (selected) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeWidth(dp(1.2f));
                paint.setColor(paper);
                tick.reset();
                tick.moveTo(x - radius * .44f, y);
                tick.lineTo(x - radius * .12f, y + radius * .31f);
                tick.lineTo(x + radius * .47f, y - radius * .31f);
                canvas.drawPath(tick, paint);
            }
        }
    }

    private final class ThemePreview extends View {
        private final int scheme;
        private final boolean selected;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path clip = new Path();
        private final Path split = new Path();

        ThemePreview(int scheme, boolean selected) {
            super(host);
            this.scheme = scheme;
            this.selected = selected;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int save = canvas.save();
            canvas.scale(getWidth() / 91f, getHeight() / 108f);
            paint.setStyle(Paint.Style.FILL);
            fill(canvas, 0, 0, 91, 108, 17.2f, panel);
            paint.setColor(selected ? ink : dark ? 0xff3a3a40 : 0xffe5e5e8);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(selected ? 1.8f : 1f);
            canvas.drawRoundRect(.8f, .8f, 90.2f, 107.2f, 17.2f, 17.2f, paint);
            paint.setStyle(Paint.Style.FILL);
            clip.reset();
            clip.addRoundRect(new RectF(4, 4, 87, 104), 13, 13, Path.Direction.CW);
            canvas.clipPath(clip);
            drawExample(canvas, scheme == 2);
            if (scheme == 0) {
                split.reset();
                split.moveTo(59, 0);
                split.lineTo(91, 0);
                split.lineTo(91, 108);
                split.lineTo(32, 108);
                split.close();
                canvas.clipPath(split);
                drawExample(canvas, true);
            }
            canvas.restoreToCount(save);
        }

        private void drawExample(Canvas canvas, boolean night) {
            paint.setColor(Color.WHITE);
            paint.setShader(new LinearGradient(0, 3, 0, 64,
                    night ? 0xff21140d : 0xff79442f, night ? 0xff3a251b : 0xffedaf96, Shader.TileMode.CLAMP));
            canvas.drawRect(4, 4, 87, 68, paint);
            paint.setShader(null);
            int rear = canvas.save();
            canvas.rotate(-10, 45, 30);
            fill(canvas, 28, 16, 63, 50, 6, night ? 0xff4b3326 : 0xffedc5b2);
            canvas.restoreToCount(rear);
            fill(canvas, 28, 12, 63, 48, 6, night ? 0xff302a29 : 0xfffaf4f2);
            fill(canvas, 39, 18, 50, 29, 2.5f, 0xffde7855);
            fill(canvas, 37, 37, 54, 40, 1.5f, night ? 0xffd6d4d4 : 0xff393636);
            fill(canvas, 4, 60, 87, 107, 8, night ? 0xff0e0e10 : 0xfff1f1f3);
            fill(canvas, 12, 64, 36, 68, 2, night ? 0xff73747b : 0xffa8a9ad);
            fill(canvas, 11, 74, 80, 96, 6, night ? 0xff1c1c1e : Color.WHITE);
            fill(canvas, 18, 79, 50, 83.5f, 2, night ? 0xffcdced0 : 0xff373839);
            fill(canvas, 18, 87, 39, 90.5f, 1.75f, night ? 0xff777981 : 0xffa8a9ad);
        }

        private void fill(Canvas canvas, float l, float t, float r, float b, float radius, int color) {
            paint.setColor(color);
            canvas.drawRoundRect(l, t, r, b, radius, radius, paint);
        }
    }

    private final class Icon extends View {
        private final String symbol;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Icon(String symbol, int color) {
            super(host);
            this.symbol = symbol;
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.8f);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float size = Math.min(dp(24), Math.min(getWidth(), getHeight()));
            int save = canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24, size / 24);
            switch (symbol) {
                case "back":
                    poly(canvas, 11, 6.2f, 5.2f, 12, 11, 17.8f);
                    canvas.drawLine(5.6f, 12, 19.4f, 12, paint);
                    break;
                case "next":
                    paint.setStrokeWidth(2.4f);
                    poly(canvas, 8, 4.5f, 16, 12, 8, 19.5f);
                    paint.setStrokeWidth(1.8f);
                    break;
                case "ai-expand":
                    poly(canvas, 7.9f, 9.4f, 12, 13.8f, 16.1f, 9.4f);
                    break;
                case "ai-eye":
                    path.reset();
                    path.moveTo(4.5f, 12);
                    path.cubicTo(8, 5, 16, 5, 19.5f, 12);
                    path.cubicTo(16, 19, 8, 19, 4.5f, 12);
                    canvas.drawPath(path, paint);
                    canvas.drawCircle(12, 12, 1.65f, paint);
                    if (isSelected()) canvas.drawLine(5, 4.5f, 19, 19.5f, paint);
                    break;
                case "ai-clipboard":
                    path.reset();
                    path.moveTo(9, 6);
                    path.lineTo(7.7f, 6);
                    path.quadTo(6.1f, 6, 6.1f, 7.6f);
                    path.lineTo(6.1f, 18);
                    path.quadTo(6.1f, 19.6f, 7.7f, 19.6f);
                    path.lineTo(16.3f, 19.6f);
                    path.quadTo(17.9f, 19.6f, 17.9f, 18);
                    path.lineTo(17.9f, 7.6f);
                    path.quadTo(17.9f, 6, 16.3f, 6);
                    path.lineTo(15, 6);
                    canvas.drawPath(path, paint);
                    canvas.drawRoundRect(9.2f, 4.4f, 14.8f, 7.6f, 1.4f, 1.4f, paint);
                    break;
                case "scan":
                    poly(canvas, 4, 9, 4, 5, 8, 5);
                    poly(canvas, 16, 5, 20, 5, 20, 9);
                    poly(canvas, 4, 15, 4, 19, 8, 19);
                    poly(canvas, 16, 19, 20, 19, 20, 15);
                    canvas.drawLine(7, 12, 17, 12, paint);
                    break;
                case "floating":
                    canvas.drawCircle(12, 12, 9.3f, paint);
                    poly(canvas, 9, 8, 12, 11.5f, 15, 8);
                    canvas.drawLine(9.2f, 11.6f, 14.8f, 11.6f, paint);
                    canvas.drawLine(9.2f, 14, 14.8f, 14, paint);
                    canvas.drawLine(12, 11.6f, 12, 16.6f, paint);
                    break;
                case "book":
                    canvas.drawRoundRect(5, 4, 19, 20, 1.5f, 1.5f, paint);
                    canvas.drawLine(9, 4, 9, 22, paint);
                    canvas.drawLine(13, 8, 15, 8, paint);
                    canvas.drawLine(13, 12, 15, 12, paint);
                    break;
                case "bell":
                    bell(canvas);
                    break;
                case "warning":
                    warning(canvas);
                    break;
                case "globe":
                    canvas.drawCircle(12, 12, 9, paint);
                    canvas.drawOval(8, 3, 16, 21, paint);
                    canvas.drawLine(3.8f, 9, 20.2f, 9, paint);
                    canvas.drawLine(3.8f, 15, 20.2f, 15, paint);
                    break;
                case "spark":
                    spark(canvas, 9, 12, 6);
                    spark(canvas, 18, 6, 2.4f);
                    spark(canvas, 18, 18, 2.1f);
                    break;
                case "money":
                    canvas.drawCircle(12, 12, 9, paint);
                    path.reset();
                    path.moveTo(14.6f, 8.8f);
                    path.cubicTo(11.1f, 5.7f, 8.5f, 9, 9.7f, 10.4f);
                    path.cubicTo(11, 11.8f, 14.4f, 11.5f, 14.7f, 13.9f);
                    path.cubicTo(15.2f, 16.4f, 11, 17.3f, 9.3f, 15.3f);
                    canvas.drawPath(path, paint);
                    canvas.drawLine(12, 6.8f, 12, 17.2f, paint);
                    break;
                case "database":
                    canvas.drawOval(4, 3.1f, 20, 9.3f, paint);
                    canvas.drawLine(4, 6.2f, 4, 18.3f, paint);
                    canvas.drawLine(20, 6.2f, 20, 18.3f, paint);
                    canvas.drawArc(4, 10.5f, 20, 16.3f, 0, 180, false, paint);
                    canvas.drawArc(4, 15.3f, 20, 21.5f, 0, 180, false, paint);
                    break;
                case "device":
                    canvas.drawRoundRect(3, 3, 15.5f, 21, 2.2f, 2.2f, paint);
                    canvas.drawLine(8, 4, 10.1f, 4, paint);
                    dot(canvas, 9.25f, 17.3f, .9f);
                    poly(canvas, 21, 6, 19, 9.1f, 21, 12, 19, 15, 21, 18);
                    break;
                case "target":
                    canvas.drawCircle(12, 12, 9.1f, paint);
                    canvas.drawCircle(12, 12, 5.3f, paint);
                    dot(canvas, 12, 12, 1.85f);
                    break;
                case "categories":
                    canvas.drawRoundRect(4, 4, 10, 10, .6f, .6f, paint);
                    canvas.drawRoundRect(14, 4, 20, 10, .6f, .6f, paint);
                    canvas.drawRoundRect(4, 14, 10, 20, .6f, .6f, paint);
                    canvas.drawCircle(17, 17, 3.1f, paint);
                    break;
                case "app-strip":
                    canvas.drawRoundRect(2, 6, 22, 18, 3, 3, paint);
                    for (int i = 0; i < 3; i++) dot(canvas, 7 + i * 5, 12, 1.5f);
                    break;
                case "app-order":
                    for (int y = 6; y <= 18; y += 6) {
                        dot(canvas, 4, y, 1.35f);
                        canvas.drawLine(9, y, 20, y, paint);
                    }
                    break;
                case "overview":
                    canvas.drawRoundRect(3, 4, 9, 10, 1, 1, paint);
                    canvas.drawRoundRect(3, 14, 9, 20, 1, 1, paint);
                    canvas.drawLine(13, 5, 21, 5, paint);
                    canvas.drawLine(13, 9, 18, 9, paint);
                    canvas.drawLine(13, 15, 21, 15, paint);
                    canvas.drawLine(13, 19, 18, 19, paint);
                    break;
                case "calendar":
                    calendar(canvas, false);
                    break;
                case "repeat":
                    calendar(canvas, true);
                    break;
                case "refresh":
                    canvas.drawArc(4, 4, 20, 20, 205, 144, false, paint);
                    canvas.drawArc(4, 4, 20, 20, 25, 143, false, paint);
                    poly(canvas, 4, 5, 4, 9, 8, 9);
                    poly(canvas, 20, 19, 20, 15, 16, 15);
                    break;
                case "download":
                case "weather":
                    cloud(canvas);
                    if (symbol.equals("download")) {
                        canvas.drawLine(12, 10, 12, 20.7f, paint);
                        poly(canvas, 8.7f, 17.2f, 12, 20.7f, 15.3f, 17.2f);
                    } else {
                        canvas.drawLine(10, 13, 10, 16, paint);
                        canvas.drawLine(10, 18, 10, 21, paint);
                        canvas.drawLine(14, 13, 14, 15, paint);
                        canvas.drawLine(14, 17.2f, 14, 20, paint);
                    }
                    break;
                case "server":
                    canvas.drawRoundRect(3, 4, 21, 12, 3, 3, paint);
                    canvas.drawRoundRect(3, 12, 21, 20, 3, 3, paint);
                    dot(canvas, 7, 8, .95f);
                    dot(canvas, 7, 16, .95f);
                    break;
                case "key":
                    path.reset();
                    path.moveTo(8.3f, 14.4f);
                    path.cubicTo(6.9f, 11, 9.2f, 9.2f, 12.3f, 6.3f);
                    path.cubicTo(14.3f, 4.3f, 15.8f, 3.7f, 17.2f, 5.1f);
                    path.lineTo(20, 7.8f);
                    path.cubicTo(22, 9.8f, 19.7f, 12.3f, 17.2f, 14.6f);
                    path.cubicTo(15.4f, 16.3f, 13.8f, 15.3f, 12.7f, 14.6f);
                    path.lineTo(6.2f, 21);
                    path.lineTo(3.2f, 21);
                    path.lineTo(3.2f, 17.9f);
                    path.lineTo(4.6f, 16.5f);
                    path.lineTo(6.6f, 16.5f);
                    path.close();
                    canvas.drawPath(path, paint);
                    dot(canvas, 16.7f, 9, .9f);
                    break;
                case "shield":
                    path.reset();
                    path.moveTo(12, 2.7f);
                    path.lineTo(20, 5.8f);
                    path.lineTo(20, 10.3f);
                    path.cubicTo(20, 15.5f, 16.7f, 19.4f, 12, 21.4f);
                    path.cubicTo(7.3f, 19.4f, 4, 15.5f, 4, 10.3f);
                    path.lineTo(4, 5.8f);
                    path.close();
                    canvas.drawPath(path, paint);
                    poly(canvas, 8.5f, 11.8f, 11, 14.3f, 15.8f, 9.4f);
                    break;
                case "lock":
                    canvas.drawRoundRect(4.5f, 10, 19.5f, 21, 2.5f, 2.5f, paint);
                    canvas.drawArc(7.5f, 3, 16.5f, 12, 180, 180, false, paint);
                    canvas.drawLine(7.5f, 7.5f, 7.5f, 10, paint);
                    canvas.drawLine(16.5f, 7.5f, 16.5f, 10, paint);
                    canvas.drawLine(12, 14.5f, 12, 16.5f, paint);
                    break;
                case "battery":
                    canvas.drawRoundRect(2, 6, 19.5f, 18, 2.5f, 2.5f, paint);
                    canvas.drawLine(22, 10.5f, 22, 13.5f, paint);
                    poly(canvas, 11.5f, 8.8f, 8.8f, 12, 12.8f, 12, 10.1f, 15.2f);
                    break;
                case "chip":
                    canvas.drawRoundRect(5, 5, 19, 19, 1.4f, 1.4f, paint);
                    canvas.drawRect(9, 9, 15, 15, paint);
                    for (int at = 9; at <= 15; at += 3) {
                        canvas.drawLine(3, at, 5, at, paint);
                        canvas.drawLine(19, at, 21, at, paint);
                        canvas.drawLine(at, 3, at, 5, paint);
                        canvas.drawLine(at, 19, at, 21, paint);
                    }
                    break;
                case "wechat":
                case "alipay":
                    path.reset();
                    path.addRoundRect(BILL_ICON, 5, 5, Path.Direction.CW);
                    canvas.clipPath(path);
                    if (!ReferenceAssets.drawBrand(canvas, host, BILL_ICON, symbol)) file(canvas, true);
                    break;
                case "export":
                case "import":
                    file(canvas, symbol.equals("import"));
                    break;
                case "trash":
                    poly(canvas, 4, 7, 20, 7);
                    poly(canvas, 9, 7, 9, 3.3f, 15, 3.3f, 15, 7);
                    poly(canvas, 5.4f, 7.4f, 6.7f, 20.7f, 17.4f, 20.7f, 18.6f, 7.4f);
                    canvas.drawLine(10, 10.5f, 10.6f, 17.4f, paint);
                    canvas.drawLine(14, 10.5f, 13.5f, 17.4f, paint);
                    break;
                case "theme":
                    path.reset();
                    path.moveTo(13, 6);
                    path.cubicTo(6, 8, 6, 17.4f, 11, 19.3f);
                    path.cubicTo(15.4f, 21, 19.6f, 18.7f, 20, 15);
                    path.cubicTo(15.5f, 16.3f, 11.4f, 13.2f, 13, 6);
                    canvas.drawPath(path, paint);
                    canvas.drawLine(3.5f, 20.5f, 21, 3, paint);
                    canvas.drawLine(5.5f, 6.3f, 4.7f, 5.5f, paint);
                    canvas.drawLine(11, 3.3f, 11, 2.5f, paint);
                    dot(canvas, 3.5f, 11, .9f);
                    break;
                case "hidden":
                    path.reset();
                    path.moveTo(3, 11.8f);
                    path.quadTo(8.5f, 3.4f, 15.4f, 6.3f);
                    path.quadTo(19, 8, 21, 12);
                    path.quadTo(15, 21.5f, 7.8f, 16.5f);
                    path.quadTo(5.3f, 15, 3, 11.8f);
                    canvas.drawPath(path, paint);
                    canvas.drawCircle(12, 12, 2.4f, paint);
                    canvas.drawLine(3, 3, 21, 21, paint);
                    break;
                case "film":
                    path.reset();
                    path.moveTo(4, 5);
                    path.quadTo(4, 4, 6, 4);
                    path.lineTo(18, 4);
                    path.quadTo(20, 4, 20, 6);
                    path.lineTo(20, 13.5f);
                    path.lineTo(13.5f, 20);
                    path.lineTo(6, 20);
                    path.quadTo(4, 20, 4, 18);
                    path.close();
                    path.moveTo(13.5f, 20);
                    path.lineTo(13.5f, 15.8f);
                    path.quadTo(13.5f, 13.5f, 15.8f, 13.5f);
                    path.lineTo(20, 13.5f);
                    canvas.drawPath(path, paint);
                    break;
                case "history":
                    canvas.drawArc(3, 3, 21, 21, 178, 304, false, paint);
                    poly(canvas, 3, 5, 3, 12, 9, 12);
                    poly(canvas, 12, 7, 12, 12, 15.4f, 14);
                    break;
                case "clock":
                    canvas.drawCircle(12, 12, 9, paint);
                    poly(canvas, 12, 6.6f, 12, 12, 15.4f, 15.2f);
                    break;
                case "send":
                    poly(canvas, 3, 10.5f, 21, 3.5f, 14.4f, 21, 10.4f, 13.9f, 3, 10.5f);
                    canvas.drawLine(10.4f, 13.9f, 21, 3.5f, paint);
                    break;
                case "info":
                    canvas.drawCircle(12, 12, 9, paint);
                    dot(canvas, 12, 8, .95f);
                    canvas.drawLine(12, 11, 12, 16, paint);
                    break;
                default:
                    break;
            }
            canvas.restoreToCount(save);
        }

        private void bell(Canvas canvas) {
            path.reset();
            path.moveTo(4, 17.7f);
            path.quadTo(6.2f, 16.2f, 6.2f, 11.4f);
            path.quadTo(6.2f, 7.5f, 10.7f, 5.6f);
            path.quadTo(10.7f, 3f, 12, 3f);
            path.quadTo(13.3f, 3f, 13.3f, 5.6f);
            path.quadTo(17.8f, 7.5f, 17.8f, 11.4f);
            path.quadTo(17.8f, 16.2f, 20, 17.7f);
            path.close();
            canvas.drawPath(path, paint);
            canvas.drawArc(9, 15.7f, 15, 21.9f, 0, 180, false, paint);
            canvas.drawArc(2.6f, 2.9f, 12.4f, 13.5f, 180, 52, false, paint);
            canvas.drawArc(11.6f, 2.9f, 21.4f, 13.5f, 308, 52, false, paint);
        }

        private void warning(Canvas canvas) {
            path.reset();
            path.moveTo(10.7f, 3.8f);
            path.quadTo(12, 2.1f, 13.3f, 3.8f);
            path.lineTo(21.6f, 18);
            path.quadTo(22.7f, 20.2f, 20.5f, 20.2f);
            path.lineTo(3.5f, 20.2f);
            path.quadTo(1.3f, 20.2f, 2.4f, 18);
            path.close();
            canvas.drawPath(path, paint);
            canvas.drawLine(12, 9, 12, 13.2f, paint);
            dot(canvas, 12, 16.2f, .93f);
        }

        private void spark(Canvas canvas, float x, float y, float width) {
            path.reset();
            path.moveTo(x, y - width);
            path.quadTo(x + .4f, y - .4f, x + width, y);
            path.quadTo(x + .4f, y + .4f, x, y + width);
            path.quadTo(x - .4f, y + .4f, x - width, y);
            path.quadTo(x - .4f, y - .4f, x, y - width);
            path.close();
            canvas.drawPath(path, paint);
        }

        private void calendar(Canvas canvas, boolean repeat) {
            if (repeat) {
                poly(canvas, 20, 9.8f, 20, 5, 4, 5, 4, 20.2f, 13, 20.2f);
                canvas.drawLine(4, 11, 15.5f, 11, paint);
                canvas.drawArc(14, 13, 21.5f, 21, 35, 290, false, paint);
                poly(canvas, 18, 12.2f, 21.4f, 14.5f, 18.7f, 17);
            } else {
                canvas.drawRoundRect(4, 5, 20, 21, 2, 2, paint);
                canvas.drawLine(4, 10.5f, 20, 10.5f, paint);
                canvas.drawRect(8, 14, 10.2f, 16.2f, paint);
            }
            canvas.drawLine(8, 3, 8, 7.2f, paint);
            canvas.drawLine(16, 3, 16, 7.2f, paint);
        }

        private void cloud(Canvas canvas) {
            path.reset();
            path.moveTo(6, 17);
            path.cubicTo(1.8f, 16, 1.6f, 10.5f, 7.1f, 9.5f);
            path.cubicTo(8.2f, 3.3f, 17.2f, 3, 18.1f, 10.4f);
            path.cubicTo(23.7f, 10.7f, 24, 16, 19, 17.5f);
            canvas.drawPath(path, paint);
        }

        private void file(Canvas canvas, boolean inbound) {
            path.reset();
            path.moveTo(inbound ? 11 : 12, 21);
            path.lineTo(inbound ? 17.5f : 6.7f, 21);
            if (inbound) {
                path.quadTo(19, 21, 19, 19.5f);
                path.lineTo(19, 8.5f);
            } else {
                path.quadTo(5, 21, 5, 19.2f);
                path.lineTo(5, 4.8f);
            }
            if (inbound) {
                path.lineTo(13.5f, 3);
                path.lineTo(6.7f, 3);
                path.quadTo(5, 3, 5, 4.8f);
                path.lineTo(5, 13);
            } else {
                path.quadTo(5, 3, 6.7f, 3);
                path.lineTo(13.5f, 3);
                path.lineTo(19, 8.5f);
                path.lineTo(19, 13);
            }
            path.moveTo(13.5f, 3);
            path.lineTo(13.5f, 7.4f);
            path.quadTo(13.5f, 8.5f, 14.7f, 8.5f);
            path.lineTo(19, 8.5f);
            canvas.drawPath(path, paint);
            float x = inbound ? 2.4f : 14;
            canvas.drawLine(x, 18.8f, x + 6, 18.8f, paint);
            poly(canvas, x + 3.6f, 16.3f, x + 6.1f, 18.8f, x + 3.6f, 21.3f);
        }

        private void dot(Canvas canvas, float x, float y, float radius) {
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x, y, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
        }

        private void poly(Canvas canvas, float... values) {
            path.reset();
            path.moveTo(values[0], values[1]);
            for (int i = 2; i < values.length; i += 2) path.lineTo(values[i], values[i + 1]);
            canvas.drawPath(path, paint);
        }
    }
}
