package io.tallygarden.ledger;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.LruCache;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class ReferenceAssets {
    private static final Pattern NON_BRAND_CHARACTERS = Pattern.compile("[^a-z0-9_\\p{IsHan}]");
    private static final String TRANSACTION_SEPARATOR = " · ";
    private static final Map<String, String> BRAND_TITLES = new HashMap<>();
    private static final Map<String, String> APP_NAMES = new HashMap<>();
    private static final Map<String, String> ALIASES = aliases();
    private static final Map<String, Typeface> FONTS = new HashMap<>();

    // Text-only merchant lookups (including local assistant queries) need no Android graphics.
    private static final class Artwork {
        static final Paint PAINT = new Paint(Paint.FILTER_BITMAP_FLAG);
        static final LruCache<String, Integer> IDS = new LruCache<>(256);
        static final LruCache<String, Bitmap> MARKS = new LruCache<String, Bitmap>(9 * 1024 * 1024) {
            @Override protected int sizeOf(String name, Bitmap bitmap) { return bitmap.getByteCount(); }
        };
    }

    private ReferenceAssets() {}

    static Typeface numbers(Context context, int weight) {
        int selected = weight >= 900 ? 900 : weight >= 800 ? 800 : weight >= 700 ? 700 : 600;
        return font(context, "Nunito-" + selected, selected >= 800 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    static Typeface text(Context context, int weight) {
        String style = weight >= 700 ? "Bold" : weight >= 600 ? "Semibold" : weight >= 500 ? "Medium" : "Regular";
        return font(context, "MiSans-" + style, weight >= 600 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    static Typeface icons(Context context) {
        return font(context, "Tabler", Typeface.DEFAULT);
    }

    private static synchronized Typeface font(Context context, String name, Typeface fallback) {
        Typeface face = FONTS.get(name);
        if (face != null) return face;
        int id = resourceId(context, "font", name.toLowerCase(Locale.ROOT).replace('-', '_'));
        try {
            face = id == 0 ? fallback : context.getResources().getFont(id);
        } catch (RuntimeException unavailable) {
            face = fallback;
        }
        FONTS.put(name, face);
        return face;
    }

    static synchronized Bitmap brand(Context context, String... labels) {
        for (String label : labels) {
            String key = brandKey(context, label);
            if (key == null) continue;
            Bitmap cached = Artwork.MARKS.get(key);
            if (cached != null) return cached;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = key.equals("cmbc") ? 1 : 2;
            options.inScaled = false;
            Bitmap image = BitmapFactory.decodeResource(context.getResources(), brandId(context, key), options);
            if (image != null) {
                Artwork.MARKS.put(key, image);
                return image;
            }
        }
        return null;
    }

    private static int resourceId(Context context, String type, String name) {
        int found = context.getResources().getIdentifier(name, type, context.getPackageName());
        if (found != 0) return found;
        return context.getResources().getIdentifier(name, type, ReferenceAssets.class.getPackage().getName());
    }

    private static int brandId(Context context, String name) {
        // Resource filenames are ASCII. Chinese labels resolve through ALIASES instead.
        for (int i = 0; i < name.length(); i++) if (name.charAt(i) > 127) return 0;
        Integer cached = Artwork.IDS.get(name);
        if (cached != null) return cached;
        int id = resourceId(context, "raw", "brand_" + name);
        Artwork.IDS.put(name, id);
        return id;
    }

    static boolean drawBrand(Canvas canvas, Context context, RectF bounds, String... names) {
        Bitmap image = brand(context, names);
        if (image == null) return false;
        canvas.drawBitmap(image, null, bounds, Artwork.PAINT);
        return true;
    }

    static String brandTitle(String label) {
        if (label == null) return "";
        if (APP_NAMES.containsKey(label)) return label;
        String identifier = normalize(label);
        if (identifier.startsWith("brand")) identifier = identifier.substring("brand".length());
        return BRAND_TITLES.getOrDefault(ALIASES.getOrDefault(identifier, identifier), label);
    }

    static String merchantTitle(Context context, String merchant) {
        return FrequentApps.find(context, merchant) == null ? brandTitle(merchant) : merchant;
    }

    static Bitmap appIcon(Context context, String name, String key) {
        if (name.isEmpty() || key.isEmpty()) return null;
        return key.startsWith(FrequentApps.IMAGE) ? ReceiptIcons.custom(context, name, key) : brand(context, key);
    }

    static Bitmap receiptIcon(Context context, Ledger.Entry entry, String merchant, String... fallbacks) {
        Bitmap app = entry == null ? null : appIcon(context, entry.appName, entry.appIcon);
        return app != null ? app : merchantIcon(context, merchant, fallbacks);
    }

    static int iconColor(Bitmap icon, int fallback) {
        Bitmap sample = Bitmap.createScaledBitmap(icon, 24, 24, true);
        int[] pixels = new int[24 * 24];
        sample.getPixels(pixels, 0, 24, 0, 0, 24, 24);
        return OverviewPalette.iconColor(pixels, fallback);
    }

    // Keep custom merchant artwork separate from account and payment-method icons.
    static String merchantIconKey(Context context, String merchant, String... fallbacks) {
        FrequentApps.Item app = FrequentApps.find(context, merchant);
        if (app != null) return app.iconKey;
        return receiptBrand(context, merchant, fallbacks);
    }

    static Bitmap merchantIcon(Context context, String merchant, String... fallbacks) {
        FrequentApps.Item app = FrequentApps.find(context, merchant);
        if (app != null) return FrequentApps.bitmap(context, app);
        String key = receiptBrand(context, merchant, fallbacks);
        return key == null ? null : brand(context, key);
    }

    private static String receiptBrand(Context context, String merchant, String[] fallbacks) {
        String key = brandKey(context, merchant);
        for (String fallback : fallbacks) {
            if (key != null) break;
            key = brandKey(context, fallback);
        }
        return key;
    }

    static String entryTitle(String note, String fallback) {
        if (note == null || note.isEmpty()) return fallback;
        int delimiter = note.indexOf(TRANSACTION_SEPARATOR);
        if (delimiter < 0) return brandTitle(note);
        String title = note.substring(0, delimiter);
        String identifier = normalize(title);
        if (!BRAND_TITLES.containsKey(identifier) && !ALIASES.containsKey(identifier) && !APP_NAMES.containsKey(title)) return note;
        return brandTitle(title);
    }

    static String entryMerchant(Context context, String storedNote) {
        if (storedNote == null || storedNote.isEmpty()) return "";
        int delimiter = storedNote.indexOf(TRANSACTION_SEPARATOR);
        String candidate = delimiter < 0 ? storedNote : storedNote.substring(0, delimiter);
        if (candidate.isEmpty() || candidate.length() > 160) return "";
        // Custom shortcuts store explicit merchant metadata. Don't reinterpret old free-form notes.
        if (APP_NAMES.containsKey(candidate)) return candidate;
        String key = normalize(candidate);
        if (key.startsWith("brand")) key = key.substring("brand".length());
        String alias = ALIASES.get(key);
        return brandId(context, key) != 0 || (alias != null && brandId(context, alias) != 0) ? candidate : "";
    }

    static String entryRemark(String storedNote, String merchant) {
        if (merchant.isEmpty()) return storedNote;
        int start = merchant.length() + TRANSACTION_SEPARATOR.length();
        return storedNote.length() < start ? "" : storedNote.substring(start);
    }

    static String merchantNote(String merchant, String remark) {
        if (merchant.isEmpty()) return remark;
        return remark.isEmpty() ? merchant : merchant + TRANSACTION_SEPARATOR + remark;
    }

    static String brandKey(Context context, String label) {
        if (label == null || label.isEmpty() || label.length() > 160) return null;
        String appKey = APP_NAMES.get(label);
        if (appKey != null && brandId(context, appKey) != 0) return appKey;
        String name = normalize(label);
        if (name.startsWith("brand")) name = name.substring("brand".length());
        if (brandId(context, name) != 0) return name;
        String alias = ALIASES.get(name);
        if (alias != null && brandId(context, alias) != 0) return alias;
        for (Map.Entry<String, String> entry : ALIASES.entrySet()) {
            if (name.contains(entry.getKey()) && brandId(context, entry.getValue()) != 0) return entry.getValue();
        }
        return null;
    }

    private static String normalize(String label) {
        return NON_BRAND_CHARACTERS.matcher(label.trim().toLowerCase(Locale.ROOT)).replaceAll("");
    }

    private static Map<String, String> aliases() {
        Map<String, String> names = new LinkedHashMap<>();
        for (FrequentApps.Item app : FrequentApps.catalog()) APP_NAMES.put(app.name, app.icon);
        add(names, "cmb", "招商银行", "招商", "招行");
        add(names, "icbc", "工商银行", "工商信用卡", "工行", "工行信用卡");
        add(names, "cmbc", "民生银行", "中国民生银行", "民生信用卡");
        add(names, "boc", "中国银行", "中行");
        add(names, "chase", "Chase", "大通银行");
        add(names, "capitalone", "Capital One");
        add(names, "usbank", "U.S. Bank", "美国合众银行");
        add(names, "dbs", "星展银行", "DBS");
        add(names, "ccb", "建设银行", "建行");
        add(names, "abc", "农业银行", "农行");
        add(names, "psbc", "邮政储蓄银行", "邮储", "邮储银行");
        add(names, "creditcard", "信用卡");
        add(names, "huabei", "花呗");
        add(names, "baitiao", "京东白条", "白条");
        add(names, "googlepay", "Google Pay", "G Pay");
        add(names, "alipay", "支付宝");
        add(names, "wechat", "微信", "WeChat Pay");
        add(names, "plasma", "Plasma 卡");
        add(names, "appstore", "美国区", "土耳其区", "日本区", "App Store");
        add(names, "didi", "滴滴出行", "滴滴打车", "滴滴");
        add(names, "eleme", "饿了么", "淘宝闪购");
        add(names, "luckin", "瑞幸咖啡", "瑞幸", "Luckin Coffee");
        add(names, "hema", "盒马鲜生", "盒马");
        add(names, "meituanwaimai", "美团外卖");
        add(names, "meituan", "美团");
        add(names, "mcdonalds", "麦当劳", "McDonald’s");
        add(names, "kfc", "肯德基");
        add(names, "haidilao", "海底捞");
        add(names, "mixue", "蜜雪冰城", "蜜雪");
        add(names, "heytea", "喜茶");
        add(names, "starbucks", "星巴克");
        add(names, "samsclub", "山姆会员店", "山姆");
        add(names, "jdfinance", "京东金融");
        add(names, "jd", "京东");
        add(names, "taobao", "淘宝", "天猫");
        add(names, "pinduoduo", "拼多多");
        add(names, "ctrip", "携程");
        add(names, "railway12306", "铁路12306", "12306");
        add(names, "maoyan", "猫眼");
        add(names, "aliyundrive", "阿里云盘");
        add(names, "aliyun", "阿里云");
        add(names, "baidunetdisk", "百度网盘");
        add(names, "tencentcloud", "腾讯云");
        add(names, "chatgpt", "ChatGPT Plus", "OpenAI");
        add(names, "gemini", "Google Gemini", "Gemini Advanced", "Google AI Pro");
        add(names, "claude", "Claude", "Claude Pro", "Anthropic");
        add(names, "doubao", "豆包");
        add(names, "duolingo", "Duolingo", "多邻国", "Super 年付");
        add(names, "qqmusic", "QQ 音乐");
        add(names, "github", "GitHub", "GitHub Copilot", "Copilot Pro");
        add(names, "telegram", "Telegram", "Telegram Premium");
        add(names, "firecrawl", "Firecrawl", "Firecrawl Hobby");
        add(names, "cloudflare", "Cloudflare", "Workers Paid");
        add(names, "raycast", "Raycast", "Raycast Pro 年付");
        add(names, "onepassword", "1Password", "1Password 个人");
        add(names, "spotify", "Spotify", "Spotify Premium");
        add(names, "netflix", "Netflix", "Netflix 标准");
        add(names, "x", "X 订阅");
        add(names, "icloud", "iCloud+", "iCloud 储存空间");
        add(names, "googleone", "Google One");
        add(names, "microsoft365", "Microsoft 365", "Office 365");
        add(names, "youtube", "YouTube Premium");
        add(names, "youtubemusic", "YouTube Music");
        add(names, "applemusic", "Apple Music", "苹果音乐");
        add(names, "bilibili", "哔哩哔哩", "B站", "大会员季卡");
        add(names, "neteasemusic", "网易云音乐", "黑胶 VIP 年付");
        add(names, "tencentvideo", "腾讯视频");
        add(names, "iqiyi", "爱奇艺");
        add(names, "youku", "优酷");
        add(names, "chinamobile", "中国移动");
        add(names, "chinatelecom", "中国电信");
        add(names, "chinaunicom", "中国联通");
        return names;
    }

    private static void add(Map<String, String> target, String key, String... aliases) {
        if (aliases.length != 0) BRAND_TITLES.put(key, aliases[0]);
        for (String alias : aliases) target.put(normalize(alias), key);
    }
}
