package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.net.Uri;
import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Platform names and their artwork are shared by the activity and the screenshot review window. */
final class FrequentApps {
    static final String MODE = "frequent_apps_mode";
    static final String OFF = "off", FIXED = "fixed", AFTER_CATEGORIES = "after_categories";
    private static final String STORAGE = "ledger_frequent_apps", ORDER = "apps";
    static final String IMAGE = "image:";
    private static final Pattern IMAGE_KEY = Pattern.compile(IMAGE
            + "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final int SIDE = 192, MAX_APPS = 500;
    private static final int MAX_IMAGE_CHARS = 192 * 1024, MAX_TOTAL_CHARS = 6 * 1024 * 1024;

    static final class Item {
        final String name, icon, iconKey, group;

        Item(String name, String icon) {
            this(name, icon, "");
        }

        Item(String name, String icon, String group) {
            this.group = group;
            this.name = name.trim();
            this.icon = icon;
            iconKey = iconKey(icon);
        }
    }

    static String iconKey(String icon) {
        return icon.startsWith(IMAGE) ? IMAGE + java.util.UUID.nameUUIDFromBytes(
                icon.getBytes(java.nio.charset.StandardCharsets.US_ASCII)) : icon;
    }

    static List<Item> catalog() { return AppIconCatalog.ALL; }
    static List<Item> defaults() { return new ArrayList<>(AppIconCatalog.DEFAULTS); }

    static String mode(Context context) {
        return normalizeMode(ThemeColors.settings(context).getString(MODE, AFTER_CATEGORIES));
    }

    static String normalizeMode(String value) {
        return OFF.equals(value) || FIXED.equals(value) ? value : AFTER_CATEGORIES;
    }

    private final SharedPreferences storage;

    FrequentApps(Context context) {
        this(context, DemoMode.enabled(context));
    }

    private FrequentApps(Context context, boolean demo) {
        storage = DemoMode.storage(context, STORAGE, demo);
    }

    // A receipt list may request hundreds of icons. Index once per settings change.
    private static final class Index {
        final SharedPreferences storage;
        final String source;
        final List<Item> items;
        final Map<String, Item> byName = new HashMap<>();

        Index(SharedPreferences storage, String source) {
            this.storage = storage;
            this.source = source;
            List<Item> order;
            try {
                order = source == null ? AppIconCatalog.DEFAULTS : decode(new JSONArray(source));
            } catch (JSONException | IllegalArgumentException invalid) {
                order = AppIconCatalog.DEFAULTS;
            }
            items = order;
            for (Item item : items) byName.put(item.name, item);
        }
    }

    private static volatile Index cached;
    private Index index() {
        String raw = storage.getString(ORDER, null);
        Index found = cached;
        if (found == null || found.storage != storage || !java.util.Objects.equals(found.source, raw)) {
            cached = found = new Index(storage, raw);
        }
        return found;
    }

    List<Item> items() { return new ArrayList<>(index().items); }

    static Item find(Context context, String name) {
        return find(context, name, DemoMode.enabled(context));
    }

    static Item find(Context context, String name, boolean demo) {
        if (name == null || name.isEmpty() || name.length() > 48) return null;
        return new FrequentApps(context, demo).index().byName.get(name);
    }

    void save(List<Item> order) {
        try {
            storage.edit().putString(ORDER, encode(order).toString()).apply();
        } catch (JSONException invalid) {
            throw new IllegalArgumentException("无法保存常用平台", invalid);
        }
    }

    static JSONArray encode(List<Item> order) throws JSONException {
        validate(order);
        JSONArray result = new JSONArray();
        for (Item item : order) {
            result.put(new JSONObject().put("name", item.name).put("icon", item.icon));
        }
        return result;
    }

    static List<Item> decode(JSONArray rows) throws JSONException {
        if (rows.length() > MAX_APPS) throw new IllegalArgumentException("常用平台最多添加 " + MAX_APPS + " 个");
        List<Item> result = new ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            // Older preferences and backups may carry a now-unused category.
            result.add(new Item(row.getString("name"), row.getString("icon")));
        }
        validate(result);
        return result;
    }

    static boolean validName(String name) {
        return name != null && !name.isEmpty() && name.equals(name.trim())
                && name.codePointCount(0, name.length()) <= 24 && !name.contains(" · ")
                && name.chars().noneMatch(Character::isISOControl);
    }

    static boolean validIconKey(String key) {
        return key != null && (AppIconCatalog.contains(key) || IMAGE_KEY.matcher(key).matches());
    }

    private static void validate(List<Item> items) {
        if (items.size() > MAX_APPS) throw new IllegalArgumentException("常用平台最多添加 " + MAX_APPS + " 个");
        Set<String> names = new HashSet<>();
        int total = 0;
        for (Item item : items) {
            String name = item.name;
            if (!validName(name)) {
                throw new IllegalArgumentException("请输入 1 至 24 个字符的平台名称，不能含有「 · 」分隔符");
            }
            if (!names.add(name.toLowerCase(Locale.ROOT))) throw new IllegalArgumentException("已添加同名平台");
            if (!AppIconCatalog.contains(item.icon) && !isImageData(item.icon)) {
                throw new IllegalArgumentException("请选择平台图标");
            }
            total += item.icon.length();
            if (total > MAX_TOTAL_CHARS) throw new IllegalArgumentException("导入的图标总大小超过限制");
        }
    }

    static void validateBackup(JSONArray rows) throws JSONException {
        for (Item item : decode(rows)) {
            if (item.icon.startsWith(IMAGE) && !validImage(item.icon)) {
                throw new IllegalArgumentException("备份中的常用平台图标无效");
            }
        }
    }

    // Store a bounded, square thumbnail so photos can be moved or deleted after import.
    static String importIcon(Context context, Uri source) {
        if (source == null || !"content".equals(source.getScheme())) throw new IllegalArgumentException("请选择图片");
        Bitmap photo = WalletArtwork.accountPhoto(context, source.toString(), SIDE * 2);
        if (photo == null) throw new IllegalArgumentException("无法读取图片，请换一张试试");
        int length = Math.min(photo.getWidth(), photo.getHeight());
        int x = (photo.getWidth() - length) / 2, y = (photo.getHeight() - length) / 2;
        Bitmap square = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888);
        new Canvas(square).drawBitmap(photo, new Rect(x, y, x + length, y + length),
                new Rect(0, 0, SIDE, SIDE), new Paint(Paint.FILTER_BITMAP_FLAG));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!square.compress(Bitmap.CompressFormat.WEBP, 94, output)) {
            throw new IllegalArgumentException("无法保存图标");
        }
        return IMAGE + Base64.getEncoder().encodeToString(output.toByteArray());
    }

    private static final class Images {
        static final LruCache<String, Bitmap> CACHE = new LruCache<>(24);
    }

    private static boolean isImageData(String icon) {
        return icon != null && icon.startsWith(IMAGE) && icon.length() > IMAGE.length()
                && icon.length() <= MAX_IMAGE_CHARS;
    }

    static boolean validImage(String icon) {
        return isImageData(icon) && decodeImage(icon) != null;
    }

    private static Bitmap decodeImage(String icon) {
        try {
            byte[] bytes = Base64.getDecoder().decode(icon.substring(IMAGE.length()));
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
            if (options.outWidth != SIDE || options.outHeight != SIDE || !"image/webp".equals(options.outMimeType)) return null;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static Bitmap bitmap(Context context, Item item) {
        if (!item.icon.startsWith(IMAGE)) return ReferenceAssets.brand(context, item.icon);
        return customBitmap(DemoMode.enabled(context), item.iconKey, () -> item.icon);
    }

    static Bitmap customBitmap(boolean demo, String iconKey, Supplier<String> readIcon) {
        if (iconKey == null || !IMAGE_KEY.matcher(iconKey).matches()) return null;
        // A receipt can carry only an image reference. Never satisfy that lookup from the other book.
        return cachedBitmap(DemoMode.storageName(iconKey, demo), readIcon);
    }

    static Bitmap embeddedBitmap(String icon) {
        // Category photos supply the full image data, not a reference to a ledger row.
        return cachedBitmap(icon, () -> icon);
    }

    private static Bitmap cachedBitmap(String cacheKey, Supplier<String> readIcon) {
        Bitmap cached = Images.CACHE.get(cacheKey);
        if (cached != null) return cached;
        String icon = readIcon.get();
        if (!isImageData(icon)) return null;
        Bitmap bitmap = decodeImage(icon);
        if (bitmap != null) Images.CACHE.put(cacheKey, bitmap);
        return bitmap;
    }
}
