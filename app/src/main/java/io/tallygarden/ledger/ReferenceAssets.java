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
    private static final Map<String, String> ALIASES = aliases();
    private static final Map<String, Typeface> FONTS = new HashMap<>();
    private static final Map<String, Integer> BRAND_IDS = new HashMap<>();
    private static final Paint BITMAP_PAINT = new Paint(Paint.FILTER_BITMAP_FLAG);
    private static final LruCache<String, Bitmap> MARKS = new LruCache<String, Bitmap>(9 * 1024 * 1024) {
        @Override protected int sizeOf(String name, Bitmap bitmap) { return bitmap.getByteCount(); }
    };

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
            Bitmap cached = MARKS.get(key);
            if (cached != null) return cached;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 2;
            options.inScaled = false;
            Bitmap image = BitmapFactory.decodeResource(context.getResources(), brandId(context, key), options);
            if (image != null) {
                MARKS.put(key, image);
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
        return BRAND_IDS.computeIfAbsent(name, key -> resourceId(context, "raw", "brand_" + key));
    }

    static boolean drawBrand(Canvas canvas, Context context, RectF bounds, String... names) {
        Bitmap image = brand(context, names);
        if (image == null) return false;
        canvas.drawBitmap(image, null, bounds, BITMAP_PAINT);
        return true;
    }

    static String brandTitle(String label) {
        if (label == null) return "";
        String identifier = normalize(label);
        if (identifier.startsWith("brand")) identifier = identifier.substring("brand".length());
        return BRAND_TITLES.getOrDefault(ALIASES.getOrDefault(identifier, identifier), label);
    }

    static String entryTitle(String note, String fallback) {
        if (note == null || note.isEmpty()) return fallback;
        int delimiter = note.indexOf(TRANSACTION_SEPARATOR);
        if (delimiter < 0) return brandTitle(note);
        String title = note.substring(0, delimiter);
        String identifier = normalize(title);
        if (!BRAND_TITLES.containsKey(identifier) && !ALIASES.containsKey(identifier)) return note;
        return brandTitle(title);
    }

    static synchronized String entryMerchant(Context context, String storedNote) {
        if (storedNote == null || storedNote.isEmpty()) return "";
        int delimiter = storedNote.indexOf(TRANSACTION_SEPARATOR);
        String candidate = delimiter < 0 ? storedNote : storedNote.substring(0, delimiter);
        if (brand(context, candidate) == null) return "";
        String key = normalize(candidate);
        if (key.startsWith("brand")) key = key.substring("brand".length());
        return brandId(context, key) != 0 || ALIASES.containsKey(key) ? candidate : "";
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
        add(names, "cmb", "招商银行", "招商", "招行");
        add(names, "icbc", "工商银行", "工商信用卡", "工行");
        add(names, "ccb", "建设银行", "建行");
        add(names, "abc", "农业银行", "农行");
        add(names, "psbc", "邮政储蓄银行", "邮储");
        add(names, "alipay", "支付宝");
        add(names, "wechat", "微信", "WeChat Pay");
        add(names, "plasma", "Plasma 卡");
        add(names, "appstore", "美国区", "土耳其区", "日本区", "App Store");
        add(names, "didi", "滴滴出行", "滴滴打车", "滴滴");
        add(names, "eleme", "饿了么");
        add(names, "luckin", "瑞幸咖啡", "瑞幸", "Luckin Coffee");
        add(names, "hema", "盒马鲜生", "盒马");
        add(names, "meituan", "美团", "美团外卖");
        add(names, "mcdonalds", "麦当劳", "McDonald’s");
        add(names, "kfc", "肯德基");
        add(names, "haidilao", "海底捞");
        add(names, "mixue", "蜜雪冰城", "蜜雪");
        add(names, "heytea", "喜茶");
        add(names, "starbucks", "星巴克");
        add(names, "samsclub", "山姆会员店", "山姆");
        add(names, "jdfinance", "京东金融", "京东白条");
        add(names, "jd", "京东");
        add(names, "taobao", "淘宝", "天猫");
        add(names, "pinduoduo", "拼多多");
        add(names, "ctrip", "携程");
        add(names, "railway12306", "铁路12306", "12306");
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
