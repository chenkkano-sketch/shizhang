package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;

import java.util.Locale;
import java.util.regex.Pattern;

final class ThemeColors {
    private static final Pattern AMOUNTS = Pattern.compile(
            "(?:[+−-]?(?:US\\$|HK\\$|CA\\$|NT\\$|JP¥|[¥￥$€£₩₺])|\\b(?:CNY|USD|EUR|GBP|HKD|TWD|JPY|KRW|CAD|TRY|BTC|ETH|USDT|USDC|SOL|BNB) )"
                    + "[+−-]?[0-9][0-9,]*(?:\\.[0-9]+)?");

    static SharedPreferences settings(Context context) {
        // Keep one historical file for the activity and background services, regardless of applicationId.
        return context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE);
    }

    static boolean dark(Context context) {
        String mode = settings(context).getString("appearance_theme", "system").toLowerCase(Locale.ROOT);
        if (mode.equals("dark") || mode.equals("深色")) return true;
        if (mode.equals("light") || mode.equals("浅色")) return false;
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static boolean hidden(Context context) {
        return settings(context).getBoolean("hide_amounts", false);
    }

    static String mask(Context context, String value) {
        return hidden(context) ? AMOUNTS.matcher(value).replaceAll("••••") : value;
    }

    static int text(Context context, int color) {
        return text(dark(context), color);
    }

    static int text(boolean dark, int color) {
        if (!dark) return color;
        int rgb = color & 0x00ffffff;
        if (rgb == 0x000966e9 || rgb == 0x000964e8 || rgb == 0x00006be8) return retainAlpha(color, 0x005b9dff);
        int brightness = max(color);
        if (brightness >= 210 || brightness - min(color) > 22) return color;
        if (brightness <= 52) return retainAlpha(color, 0x00f2f2f4);
        return retainAlpha(color, 0x00a3a3aa);
    }

    static int surface(Context context, int color) {
        if (!dark(context) || Color.alpha(color) == 0) return color;
        int maximum = max(color), minimum = min(color);
        if (minimum < 195 || maximum - minimum > 39) return color;
        if (minimum >= 248) return retainAlpha(color, 0x001c1c1f);
        if (minimum >= 232) return retainAlpha(color, 0x000d0d0f);
        return retainAlpha(color, 0x002a2a31);
    }

    private static int max(int color) {
        return Math.max(Color.red(color), Math.max(Color.green(color), Color.blue(color)));
    }

    private static int min(int color) {
        return Math.min(Color.red(color), Math.min(Color.green(color), Color.blue(color)));
    }

    private static int retainAlpha(int old, int rgb) {
        return (old & 0xff000000) | rgb;
    }
}
