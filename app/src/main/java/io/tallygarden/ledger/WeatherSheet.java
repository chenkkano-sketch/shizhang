package io.tallygarden.ledger;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class WeatherSheet {
    private static final int WHITE = 0xfffefefe;
    private static final int INK = 0xff1b1b1d;
    private static final int MUTED = 0xff66666d;
    private static final int SOFT = 0xff929299;
    private static final int PANEL = 0xffefeff1;
    private static final int BLUE = 0xff0865e5;
    private static final int LIGHT = 0xffe1ebf2;
    private static final int FADED = 0xffbed1df;
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEE", Locale.CHINA);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
            .withZone(ZoneId.systemDefault());
    private static final String[] POPULAR = {"北京", "上海", "广州", "深圳", "杭州", "成都", "南京", "武汉", "重庆", "西安", "苏州", "厦门"};

    private final Activity host;
    private final boolean demo;
    private final WeatherStore weather;
    private final WeatherLocation location;
    private final Dialog dialog;
    private final ScrollView scroll;
    private final LinearLayout body;
    private HorizontalScrollView previews;

    static void show(Activity activity) {
        show(activity, false);
    }

    static void show(Activity activity, boolean demo) {
        if (!activity.isFinishing()) new WeatherSheet(activity, demo);
    }

    static boolean onLocationPermissionResult(int requestCode, int[] grantResults) {
        return WeatherLocation.permissionResult(requestCode, grantResults);
    }

    private WeatherSheet(Activity host, boolean demo) {
        this.host = host;
        this.demo = demo;
        weather = WeatherStore.open(host);
        location = new WeatherLocation(host, weather::select, this::toast);
        dialog = new Dialog(host);
        LinearLayout sheet = sheetRoot();
        scroll = scroll();
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        body = column();
        padding(body, 18, 12, 18, 26);
        scroll.addView(body);
        Runnable unsubscribe = weather.subscribe(this::render);
        dialog.setOnDismissListener(ignored -> {
            unsubscribe.run();
            location.close();
        });
        showDialog(dialog, sheet, .935f);
        weather.refresh(false);
    }

    private void render(WeatherStore.State state) {
        int lastY = scroll.getScrollY();
        int lastX = previews == null ? 0 : previews.getScrollX();
        body.removeAllViews();
        boolean sample = demo && state.city == null;
        WeatherStore.Forecast forecast = sample ? sampleForecast() : state.forecast;
        add(body, headline(state, forecast, sample), 0, 189);

        LinearLayout actions = row();
        actions.addView(control(state.city == null && !sample ? "选择城市" : "更换城市", "pin", WHITE, INK,
                () -> chooseCity(state)), new LinearLayout.LayoutParams(0, -1, 1));
        gap(actions, 10);
        actions.addView(control("使用系统定位", "target", INK, PANEL, location::confirm),
                new LinearLayout.LayoutParams(0, -1, 1));
        add(body, actions, 12, 44);
        add(body, forecastPanel(forecast), 16, -2);

        LinearLayout heading = row();
        heading.addView(text("日历视觉效果", 15, MUTED, true), new LinearLayout.LayoutParams(0, -2, 1));
        heading.addView(text(state.preview == WeatherStore.Preview.REAL_TIME ? "跟随实时天气" : state.preview.label + " · 预览",
                13, SOFT, false));
        add(body, heading, 18, -2);

        previews = new HorizontalScrollView(host);
        previews.setHorizontalScrollBarEnabled(false);
        LinearLayout options = row();
        for (WeatherStore.Preview option : WeatherStore.Preview.values()) {
            boolean selected = option == state.preview;
            TextView chip = pill(option.symbol + "  " + option.label, selected ? WHITE : INK,
                    selected ? INK : PANEL, () -> weather.preview(option));
            chip.setSelected(selected);
            options.addView(chip, new LinearLayout.LayoutParams(-2, dp(33)));
            gap(options, 8);
        }
        previews.addView(options);
        add(body, previews, 10, 33);
        add(body, text("天气来自 Open-Meteo。手动选城使用城市中心点，系统定位需要你主动确认。位置服务始终不用公网 IP 推断城市。",
                13, SOFT, false), 16, -2);
        scroll.post(() -> scroll.scrollTo(0, lastY));
        previews.post(() -> previews.scrollTo(lastX, 0));
    }

    private LinearLayout headline(WeatherStore.State state, WeatherStore.Forecast forecast, boolean sample) {
        LinearLayout card = column();
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{forecast != null && forecast.dayTime ? 0xff315871 : 0xff344e67, 0xff4e6e8d});
        background.setCornerRadius(dp(24));
        card.setBackground(background);
        padding(card, 18, 18, 16, 16);
        LinearLayout hero = row();
        hero.setGravity(Gravity.TOP);
        LinearLayout left = column();
        LinearLayout place = row();
        place.addView(glyph("pin", LIGHT), new LinearLayout.LayoutParams(dp(15), dp(17)));
        gap(place, 6);
        TextView city = text(sample ? "武汉" : state.city == null ? "尚未选城" : state.city.name, 21, WHITE, true);
        city.setSingleLine();
        city.setEllipsize(TextUtils.TruncateAt.END);
        place.addView(city);
        String region = sample ? "湖北" : state.city == null ? "" : state.city.region;
        if (!region.isEmpty()) {
            TextView name = text(region, 13, FADED, false);
            name.setSingleLine();
            name.setEllipsize(TextUtils.TruncateAt.END);
            padding(name, 7, 0, 0, 0);
            place.addView(name);
        }
        add(left, place, 0, 25);
        String method = sample ? "示例天气" : state.city == null ? "选择城市后查询天气"
                : state.city.approximate ? "系统近似定位" : "手动选择城市";
        add(left, text(method, 13, LIGHT, false), 7, -2);
        if (sample || state.city != null) {
            double latitude = sample ? 30.593 : state.city.latitude;
            double longitude = sample ? 114.305 : state.city.longitude;
            add(left, text(coordinates(latitude, longitude), 12, FADED, false), 4, -2);
        }
        hero.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout right = column();
        right.setGravity(Gravity.RIGHT);
        LinearLayout temperature = row();
        String icon = forecast == null ? "cloud" : icon(forecast.condition, forecast.dayTime);
        temperature.addView(glyph(icon, WHITE), new LinearLayout.LayoutParams(dp(30), dp(30)));
        gap(temperature, 6);
        TextView mainTemp = text(forecast == null ? "—" : degrees(forecast.temperature), 34, WHITE, true);
        mainTemp.setTypeface(Typeface.create("sans-serif-black", Typeface.BOLD));
        temperature.addView(mainTemp);
        right.addView(temperature);
        TextView type = text(forecast == null ? state.refreshing ? "正在加载" : "天气未更新" : forecast.condition.label,
                13, LIGHT, true);
        add(right, type, 3, -2);
        hero.addView(right, new LinearLayout.LayoutParams(-2, -2));
        add(card, hero, 0, 69);

        LinearLayout badges = row();
        String apparent = forecast == null ? "—" : degrees(forecast.feelsLike);
        String humidity = forecast == null || forecast.humidity < 0 ? "—" : forecast.humidity + "%";
        String wind = forecast == null || !Double.isFinite(forecast.wind) ? "—" : Math.round(forecast.wind) + " km/h";
        badges.addView(badge("thermometer", "体感 " + apparent), new LinearLayout.LayoutParams(0, -1, 1));
        gap(badges, 7);
        badges.addView(badge("drop", "湿度 " + humidity), new LinearLayout.LayoutParams(0, -1, 1));
        gap(badges, 7);
        badges.addView(badge("wind", "风速 " + wind), new LinearLayout.LayoutParams(0, -1, 1));
        add(card, badges, 10, 29);
        LinearLayout status = row();
        String stamp = sample ? "示例天气" : state.failed && forecast != null ? "离线缓存 · " + CLOCK.format(Instant.ofEpochMilli(forecast.fetchedAt))
                : state.failed ? "暂时无法更新" : forecast == null ? state.refreshing ? "正在查询天气" : "等待更新"
                : "更新于 " + CLOCK.format(Instant.ofEpochMilli(forecast.fetchedAt));
        status.addView(text(stamp, 13, LIGHT, false), new LinearLayout.LayoutParams(0, -2, 1));
        View refresh = control(state.refreshing ? "刷新中" : "刷新", "refresh", WHITE, 0x507fa1bd,
                state.refreshing ? null : state.city == null ? () -> chooseCity(state) : () -> weather.refresh(true));
        status.addView(refresh, new LinearLayout.LayoutParams(dp(73), -1));
        add(card, status, 14, 32);
        return card;
    }

    private LinearLayout forecastPanel(WeatherStore.Forecast forecast) {
        LinearLayout panel = column();
        panel.setBackground(shape(PANEL, 20));
        padding(panel, 14, 13, 14, 10);
        LinearLayout title = row();
        title.addView(text("未来 7 天预报", 15, MUTED, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView source = text("Open-Meteo", 12, SOFT, true);
        source.setOnClickListener(view -> {
            Intent visit = new Intent(Intent.ACTION_VIEW, Uri.parse("https://open-meteo.com/"));
            try {
                host.startActivity(visit);
            } catch (android.content.ActivityNotFoundException ignored) {
                toast("Open-Meteo · open-meteo.com");
            }
        });
        title.addView(source);
        add(panel, title, 0, 18);
        List<WeatherStore.Day> days = forecast == null ? null : forecast.days;
        if (days == null || days.isEmpty()) {
            add(panel, text("暂无预报", 13, MUTED, false), 14, 27);
            return panel;
        }
        double lowest = Double.POSITIVE_INFINITY, highest = Double.NEGATIVE_INFINITY;
        for (WeatherStore.Day day : days) {
            if (Double.isFinite(day.low)) lowest = Math.min(lowest, day.low);
            if (Double.isFinite(day.high)) highest = Math.max(highest, day.high);
        }
        if (!Double.isFinite(lowest) || !Double.isFinite(highest)) {
            lowest = 0;
            highest = 1;
        }
        double range = Math.max(1, highest - lowest);
        for (int index = 0; index < days.size(); index++) {
            if (index > 0) {
                View divider = new View(host);
                divider.setBackgroundColor(0xffd9d9dc);
                add(panel, divider, 0, 1);
            }
            WeatherStore.Day day = days.get(index);
            LinearLayout line = row();
            String dayName = index == 0 ? "今天" : index == 1 ? "明天" : day.date.format(WEEKDAY).replace("星期", "周");
            line.addView(text(dayName, 14, INK, index == 0), new LinearLayout.LayoutParams(dp(43), -2));
            line.addView(glyph(icon(day.condition, true), isSnow(day.condition) ? 0xff60a6cf : 0xff357fc2),
                    new LinearLayout.LayoutParams(dp(21), dp(21)));
            gap(line, 7);
            TextView label = text(day.condition.label, 13, MUTED, false);
            label.setSingleLine();
            android.text.SpannableStringBuilder description = new android.text.SpannableStringBuilder(day.condition.label);
            if (day.probability > 0) {
                int start = description.length();
                description.append(" ").append(String.valueOf(day.probability)).append("%");
                description.setSpan(new android.text.style.ForegroundColorSpan(BLUE), start, description.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            label.setText(description);
            line.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            TextView low = text(degrees(day.low), 14, MUTED, false);
            low.setGravity(Gravity.RIGHT);
            line.addView(low, new LinearLayout.LayoutParams(dp(28), -2));
            gap(line, 7);
            line.addView(new Range((day.low - lowest) / range, (day.high - lowest) / range),
                    new LinearLayout.LayoutParams(dp(54), dp(7)));
            TextView high = text(degrees(day.high), 14, INK, true);
            high.setGravity(Gravity.RIGHT);
            line.addView(high, new LinearLayout.LayoutParams(dp(36), -2));
            add(panel, line, index == 0 ? 7 : 0, 38);
        }
        return panel;
    }

    private void chooseCity(WeatherStore.State state) {
        Dialog picker = new Dialog(host);
        LinearLayout shell = sheetRoot();
        ScrollView listScroll = scroll();
        shell.addView(listScroll, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout page = column();
        padding(page, 18, 12, 18, 24);
        listScroll.addView(page);
        add(page, text("选择天气城市", 21, INK, true), 0, -2);
        add(page, text("手动选定后将保存并直接使用，不会通过 IP 推断城市", 13, MUTED, false), 8, -2);

        LinearLayout search = row();
        search.setBackground(shape(PANEL, 17));
        padding(search, 13, 0, 12, 0);
        search.addView(glyph("search", MUTED), new LinearLayout.LayoutParams(dp(18), dp(18)));
        gap(search, 9);
        EditText field = new EditText(host);
        field.setSingleLine();
        field.setTextSize(15);
        field.setTextColor(INK);
        field.setHintTextColor(SOFT);
        field.setHint("搜索城市名或拼音（如 杭州 / hangzhou）");
        field.setInputType(InputType.TYPE_CLASS_TEXT);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        field.setBackgroundColor(Color.TRANSPARENT);
        field.setPadding(0, 0, 0, 0);
        search.addView(field, new LinearLayout.LayoutParams(0, -1, 1));
        add(page, search, 15, 46);
        LinearLayout nearby = row();
        nearby.setBackground(shape(PANEL, 17));
        padding(nearby, 13, 0, 13, 0);
        nearby.addView(glyph("target", BLUE), new LinearLayout.LayoutParams(dp(20), dp(20)));
        gap(nearby, 9);
        nearby.addView(text("使用手机系统定位", 15, BLUE, true), new LinearLayout.LayoutParams(0, -2, 1));
        nearby.addView(text("不走 IP", 13, MUTED, false));
        nearby.setOnClickListener(view -> { picker.dismiss(); location.confirm(); });
        add(page, nearby, 12, 45);

        LinearLayout cities = column();
        add(page, cities, 15, -2);
        Runnable renderLocal = () -> {
            String query = field.getText().toString().trim();
            cities.removeAllViews();
            if (query.isEmpty()) add(cities, popular(state.city, picker), 0, -2);
            add(cities, text(query.isEmpty() ? "全部常用城市" : "常用城市", 14, MUTED, true),
                    query.isEmpty() ? 16 : 0, -2);
            List<WeatherStore.City> result = WeatherCities.filter(query);
            addCityRows(cities, result, picker);
            if (!query.isEmpty()) {
                if (result.isEmpty()) add(cities, text("常用城市中没有匹配项", 13, MUTED, false), 10, -2);
                if (query.length() >= 2) {
                    add(cities, control("在线搜索  ·  Open-Meteo", "search", BLUE, PANEL,
                            () -> searchOnline(query, cities, picker, field)), 12, 42);
                }
            }
        };
        renderLocal.run();
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { renderLocal.run(); }
            @Override public void afterTextChanged(Editable text) {}
        });
        field.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_SEARCH) return false;
            String query = field.getText().toString().trim();
            if (query.length() >= 2) searchOnline(query, cities, picker, field);
            return true;
        });
        shell.setFocusableInTouchMode(true);
        shell.requestFocus();
        showDialog(picker, shell, .895f);
    }

    private void searchOnline(String query, LinearLayout results, Dialog picker, EditText field) {
        results.removeAllViews();
        add(results, text("正在查询城市", 14, MUTED, false), 4, -2);
        weather.search(query, matches -> {
            if (!picker.isShowing() || !query.equals(field.getText().toString().trim())) return;
            results.removeAllViews();
            add(results, text("搜索结果  ·  Open-Meteo", 14, MUTED, true), 0, -2);
            if (matches.isEmpty()) add(results, text("没有找到匹配城市", 13, MUTED, false), 10, -2);
            else addCityRows(results, matches, picker);
        }, () -> {
            if (!picker.isShowing() || !query.equals(field.getText().toString().trim())) return;
            results.removeAllViews();
            add(results, text("无法在线搜索。可继续使用内置城市。", 13, MUTED, false), 0, -2);
            addCityRows(results, WeatherCities.filter(query), picker);
        });
    }

    private LinearLayout popular(WeatherStore.City selected, Dialog picker) {
        LinearLayout main = column();
        add(main, text("热门城市", 14, MUTED, true), 0, -2);
        int offset = 0;
        while (offset < POPULAR.length) {
            LinearLayout cluster = row();
            for (int cell = 0; cell < 5 && offset < POPULAR.length; cell++, offset++) {
                String name = POPULAR[offset];
                boolean current = selected != null && selected.name.equals(name);
                if (selected == null && demo) current = name.equals("武汉");
                if (cell > 0) gap(cluster, 7);
                TextView chip = pill(name, current ? WHITE : INK, current ? INK : PANEL, () -> {
                    List<WeatherStore.City> found = WeatherCities.filter(name);
                    if (!found.isEmpty()) pick(found.get(0), picker);
                });
                cluster.addView(chip, new LinearLayout.LayoutParams(dp(53), -1));
            }
            add(main, cluster, 8, 33);
        }
        return main;
    }

    private void addCityRows(LinearLayout parent, List<WeatherStore.City> selected, Dialog picker) {
        for (WeatherStore.City city : selected) {
            LinearLayout item = row();
            padding(item, 7, 10, 7, 10);
            item.addView(glyph("pin", MUTED), new LinearLayout.LayoutParams(dp(22), dp(22)));
            gap(item, 19);
            LinearLayout labels = column();
            add(labels, text(city.name, 16, INK, true), 0, -2);
            if (!city.region.isEmpty()) add(labels, text(city.region, 13, MUTED, false), 6, -2);
            item.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
            item.setOnClickListener(view -> pick(city, picker));
            add(parent, item, 0, 64);
            View rule = new View(host);
            rule.setBackgroundColor(0xffe8e8ea);
            add(parent, rule, 0, 1);
        }
    }

    private void pick(WeatherStore.City city, Dialog picker) {
        picker.dismiss();
        weather.select(city);
    }

    private LinearLayout sheetRoot() {
        LinearLayout result = column();
        GradientDrawable face = shape(WHITE, 0);
        float radius = dp(30);
        face.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        result.setBackground(face);
        View handle = new View(host);
        handle.setBackground(shape(MUTED, 8));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(32), dp(4));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        grip.topMargin = dp(22);
        grip.bottomMargin = dp(10);
        result.addView(handle, grip);
        return result;
    }

    private ScrollView scroll() {
        ScrollView view = new ScrollView(host);
        view.setVerticalScrollBarEnabled(false);
        view.setFillViewport(true);
        view.setOverScrollMode(View.OVER_SCROLL_NEVER);
        return view;
    }

    private void showDialog(Dialog target, LinearLayout sheet, float fraction) {
        target.requestWindowFeature(Window.FEATURE_NO_TITLE);
        target.setContentView(sheet);
        Window window = target.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(.31f);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        target.setCanceledOnTouchOutside(true);
        target.show();
        if (window != null) {
            int screenHeight = host.getResources().getDisplayMetrics().heightPixels;
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, Math.round(screenHeight * fraction));
        }
        sheet.setTranslationY(dp(19));
        sheet.setAlpha(0);
        sheet.animate().translationY(0).alpha(1).setDuration(195).start();
    }

    private View control(String label, String symbol, int foreground, int background, Runnable tap) {
        LinearLayout button = row();
        button.setGravity(Gravity.CENTER);
        button.setBackground(shape(background, 17));
        button.addView(glyph(symbol, foreground), new LinearLayout.LayoutParams(dp(17), dp(17)));
        gap(button, 7);
        button.addView(text(label, 15, foreground, true));
        button.setContentDescription(label);
        if (tap != null) button.setOnClickListener(view -> tap.run());
        return button;
    }

    private View badge(String symbol, String caption) {
        LinearLayout group = row();
        group.setGravity(Gravity.CENTER);
        group.setBackground(shape(0x386e90ad, 13));
        group.addView(glyph(symbol, LIGHT), new LinearLayout.LayoutParams(dp(13), dp(13)));
        gap(group, 5);
        TextView value = text(caption, 12, LIGHT, true);
        value.setSingleLine();
        value.setEllipsize(TextUtils.TruncateAt.END);
        group.addView(value);
        return group;
    }

    private TextView pill(String label, int foreground, int background, Runnable tap) {
        TextView value = text(label, 14, foreground, true);
        value.setGravity(Gravity.CENTER);
        value.setBackground(shape(background, 18));
        padding(value, 12, 0, 12, 0);
        value.setOnClickListener(view -> tap.run());
        return value;
    }

    private TextView text(String value, float sp, int color, boolean bold) {
        TextView view = new TextView(host);
        view.setText(value);
        view.setTextColor(ThemeColors.text(host, color));
        view.setTextSize(sp);
        view.setIncludeFontPadding(false);
        view.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return view;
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

    private void add(LinearLayout parent, View child, int top, int height) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1, height < 0 ? height : dp(height));
        layout.topMargin = dp(top);
        parent.addView(child, layout);
    }

    private void gap(LinearLayout row, int size) {
        row.addView(new View(host), new LinearLayout.LayoutParams(dp(size), 1));
    }

    private void padding(View view, int left, int top, int right, int bottom) {
        view.setPadding(dp(left), dp(top), dp(right), dp(bottom));
    }

    private GradientDrawable shape(int color, float radius) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(ThemeColors.surface(host, color));
        background.setCornerRadius(dp(radius));
        return background;
    }

    private int dp(float value) {
        return Math.round(value * host.getResources().getDisplayMetrics().density);
    }

    private void toast(String value) {
        Toast.makeText(host, value, Toast.LENGTH_SHORT).show();
    }

    private View glyph(String symbol, int color) {
        return new WeatherGlyph(host, symbol, color);
    }

    private static String coordinates(double latitude, double longitude) {
        return String.format(Locale.ROOT, "%.3f°%s, %.3f°%s", Math.abs(latitude), latitude >= 0 ? "N" : "S",
                Math.abs(longitude), longitude >= 0 ? "E" : "W");
    }

    private static String degrees(double temperature) {
        return Double.isFinite(temperature) ? Math.round(temperature) + "°" : "—";
    }

    private static boolean isSnow(WeatherStore.Condition condition) {
        return condition == WeatherStore.Condition.SNOW || condition == WeatherStore.Condition.HEAVY_SNOW;
    }

    static String icon(WeatherStore.Condition condition, boolean dayTime) {
        switch (condition) {
            case CLEAR: return dayTime ? "sun" : "moon";
            case CLOUD: return dayTime ? "cloud" : "cloud-moon";
            case FOG: return "fog";
            case DRIZZLE: return "drizzle";
            case RAIN: return "rain";
            case SNOW: case HEAVY_SNOW: return "snow";
            case STORM: return "storm";
            default: return "cloud";
        }
    }

    static WeatherStore.Forecast sampleForecast() {
        WeatherStore.Condition[] codes = {WeatherStore.Condition.RAIN, WeatherStore.Condition.RAIN,
                WeatherStore.Condition.DRIZZLE, WeatherStore.Condition.HEAVY_SNOW, WeatherStore.Condition.HEAVY_SNOW,
                WeatherStore.Condition.SNOW, WeatherStore.Condition.SNOW};
        int[] lows = {5, 3, 1, -2, -6, -6, 0}, highs = {7, 6, 4, 1, 0, 1, 1}, rain = {100, 100, 86, 100, 99, 53, 97};
        LocalDate today = LocalDate.now();
        List<WeatherStore.Day> days = new ArrayList<>();
        for (int i = 0; i < lows.length; i++) days.add(new WeatherStore.Day(today.plusDays(i), codes[i], lows[i], highs[i], rain[i]));
        return new WeatherStore.Forecast(WeatherStore.Condition.CLOUD, 7, 3, 78, 7, false, days, 0);
    }

    private final class Range extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final double left;
        private final double right;

        Range(double left, double right) {
            super(host);
            this.left = left;
            this.right = right;
            setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override protected void onDraw(Canvas canvas) {
            float center = getHeight() / 2f;
            float height = dp(5);
            paint.setColor(0xffd7d7db);
            canvas.drawRoundRect(0, center - height / 2, getWidth(), center + height / 2, height / 2, height / 2, paint);
            if (!Double.isFinite(left) || !Double.isFinite(right)) return;
            float start = (float) Math.max(0, Math.min(getWidth() - height, left * getWidth()));
            float end = (float) Math.max(start + height, Math.min(getWidth(), right * getWidth()));
            paint.setShader(new LinearGradient(start, 0, end, 0, 0xff65aada, 0xffeca04e, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(start, center - height / 2, end, center + height / 2, height / 2, height / 2, paint);
            paint.setShader(null);
        }
    }
}
