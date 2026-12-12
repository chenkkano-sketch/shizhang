package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.net.ssl.HttpsURLConnection;

final class WeatherStore {
    private static final String PREFERENCES = "calendar-weather";
    private static final String ENABLED = "enabled";
    private static final String CITY = "selected-city";
    private static final String PREVIEW = "visual-preview";
    private static final String CACHE_KEYS = "forecast-keys";
    private static final long FORECAST_TTL = 15 * 60_000L;
    private static final long RETRY_INTERVAL = 20_000L;
    private static final int RESPONSE_CAP = 256 * 1024;
    private static final int CACHE_LIMIT = 8;

    enum Condition {
        UNKNOWN("天气", "☁"), CLEAR("晴", "☀"), CLOUD("多云", "⛅"), OVERCAST("阴", "☁"),
        FOG("雾", "≋"), DRIZZLE("细雨", "☂"), RAIN("阵雨", "☂"),
        SNOW("小阵雪", "❄"), HEAVY_SNOW("大阵雪", "❄"), STORM("雷阵雨", "ϟ");

        final String label;
        final String symbol;

        Condition(String label, String symbol) {
            this.label = label;
            this.symbol = symbol;
        }

        static Condition fromCode(int code) {
            switch (code) {
                case 0: return CLEAR;
                case 1: case 2: return CLOUD;
                case 3: return OVERCAST;
                case 45: case 48: return FOG;
                case 51: case 53: case 55: case 56: case 57: return DRIZZLE;
                case 61: case 63: case 65: case 66: case 67: case 80: case 81: case 82: return RAIN;
                case 71: case 73: case 77: case 85: return SNOW;
                case 75: case 86: return HEAVY_SNOW;
                case 95: case 96: case 97: case 99: return STORM;
                default: return UNKNOWN;
            }
        }
    }

    enum Preview {
        REAL_TIME("实时", "✧", Condition.UNKNOWN, true),
        CLEAR("晴", "☼", Condition.CLEAR, true),
        NIGHT("晴夜", "☾", Condition.CLEAR, false),
        CLOUD("多云", "⛅", Condition.CLOUD, true),
        OVERCAST("阴", "☁", Condition.OVERCAST, true),
        FOG("雾", "≋", Condition.FOG, true),
        DRIZZLE("细雨", "☂", Condition.DRIZZLE, true),
        RAIN("雨", "☂", Condition.RAIN, true),
        SNOW("雪", "❄", Condition.SNOW, true),
        STORM("雷雨", "ϟ", Condition.STORM, false);

        final String label;
        final String symbol;
        final Condition condition;
        final boolean dayTime;

        Preview(String label, String symbol, Condition condition, boolean dayTime) {
            this.label = label;
            this.symbol = symbol;
            this.condition = condition;
            this.dayTime = dayTime;
        }
    }

    static final class City {
        final String name;
        final String region;
        final String alias;
        final double latitude;
        final double longitude;
        final boolean approximate;

        City(String name, String region, String alias, double latitude, double longitude) {
            this(name, region, alias, latitude, longitude, false);
        }

        private City(String name, String region, String alias, double latitude, double longitude, boolean approximate) {
            this.name = name;
            this.region = region;
            this.alias = alias;
            this.latitude = latitude;
            this.longitude = longitude;
            this.approximate = approximate;
        }

        static City nearby(double latitude, double longitude) {
            return new City("当前位置", "", "", Math.round(latitude * 100) / 100.0,
                    Math.round(longitude * 100) / 100.0, true);
        }

        String label() {
            return region.isEmpty() || name.equals(region) ? name : name + " · " + region;
        }

        private String key() {
            return String.format(Locale.ROOT, "%.4f,%.4f", latitude, longitude);
        }

        private boolean valid() {
            return !name.isEmpty() && latitude >= -90 && latitude <= 90 && longitude >= -180 && longitude <= 180;
        }

        private JSONObject toJson() throws JSONException {
            return new JSONObject().put("name", name).put("region", region).put("alias", alias)
                    .put("latitude", latitude).put("longitude", longitude).put("approximate", approximate);
        }

        private static City fromJson(JSONObject json) {
            return new City(json.optString("name"), json.optString("region"), json.optString("alias"),
                    json.optDouble("latitude"), json.optDouble("longitude"), json.optBoolean("approximate"));
        }
    }

    static final class Day {
        final LocalDate date;
        final Condition condition;
        final double low;
        final double high;
        final int probability;

        Day(LocalDate date, Condition condition, double low, double high, int probability) {
            this.date = date;
            this.condition = condition;
            this.low = low;
            this.high = high;
            this.probability = probability;
        }
    }

    static final class Forecast {
        final Condition condition;
        final double temperature;
        final double feelsLike;
        final int humidity;
        final double wind;
        final boolean dayTime;
        final List<Day> days;
        final long fetchedAt;

        Forecast(Condition condition, double temperature, double feelsLike, int humidity, double wind,
                 boolean dayTime, List<Day> days, long fetchedAt) {
            this.condition = condition;
            this.temperature = temperature;
            this.feelsLike = feelsLike;
            this.humidity = humidity;
            this.wind = wind;
            this.dayTime = dayTime;
            this.days = Collections.unmodifiableList(days);
            this.fetchedAt = fetchedAt;
        }

        String symbol() {
            return !dayTime && (condition == Condition.CLEAR || condition == Condition.CLOUD) ? "☾" : condition.symbol;
        }

        boolean isFresh(long now) {
            return now >= fetchedAt && now - fetchedAt < FORECAST_TTL;
        }

        private static Forecast parse(JSONObject document, long fetchedAt) throws JSONException {
            JSONObject current = document.getJSONObject("current");
            double temperature = current.optDouble("temperature_2m");
            if (!Double.isFinite(temperature)) throw new JSONException("Missing current temperature");
            JSONObject daily = document.optJSONObject("daily");
            List<Day> days = new ArrayList<>();
            if (daily != null) {
                JSONArray dates = daily.optJSONArray("time");
                JSONArray codes = daily.optJSONArray("weather_code");
                JSONArray lows = daily.optJSONArray("temperature_2m_min");
                JSONArray highs = daily.optJSONArray("temperature_2m_max");
                JSONArray rain = daily.optJSONArray("precipitation_probability_max");
                for (int index = 0; dates != null && index < Math.min(7, dates.length()); index++) {
                    try {
                        LocalDate date = LocalDate.parse(dates.getString(index));
                        days.add(new Day(date, Condition.fromCode(codes == null ? -1 : codes.optInt(index, -1)),
                                lows == null ? Double.NaN : lows.optDouble(index),
                                highs == null ? Double.NaN : highs.optDouble(index),
                                rain == null ? -1 : rain.optInt(index, -1)));
                    } catch (DateTimeParseException ignored) {
                        // Skip malformed dates in otherwise usable forecasts.
                    }
                }
            }
            return new Forecast(Condition.fromCode(current.optInt("weather_code", -1)), temperature,
                    current.optDouble("apparent_temperature"), current.optInt("relative_humidity_2m", -1),
                    current.optDouble("wind_speed_10m"), current.optInt("is_day", 1) != 0, days, fetchedAt);
        }
    }

    static final class State {
        final boolean enabled;
        final City city;
        final Forecast forecast;
        final boolean refreshing;
        final boolean failed;
        final Preview preview;

        State(boolean enabled, City city, Forecast forecast, boolean refreshing, boolean failed, Preview preview) {
            this.enabled = enabled;
            this.city = city;
            this.forecast = forecast;
            this.refreshing = refreshing;
            this.failed = failed;
            this.preview = preview;
        }
    }

    private static WeatherStore instance;
    private final SharedPreferences preferences;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService remote = Executors.newFixedThreadPool(2);
    private final Set<Consumer<State>> observers = new LinkedHashSet<>();
    private boolean enabled;
    private City city;
    private Forecast forecast;
    private boolean refreshing;
    private boolean failed;
    private Preview preview;
    private long generation;
    private long lastAttempt;

    private WeatherStore(Context context) {
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
        enabled = preferences.getBoolean(ENABLED, true);
        try {
            preview = Preview.valueOf(preferences.getString(PREVIEW, Preview.REAL_TIME.name()));
        } catch (IllegalArgumentException ignored) {
            preview = Preview.REAL_TIME;
        }
        String saved = preferences.getString(CITY, "");
        if (!saved.isEmpty()) {
            try {
                City loaded = City.fromJson(new JSONObject(saved));
                if (loaded.valid()) {
                    city = loaded;
                    forecast = cached(city);
                }
            } catch (JSONException ignored) {
                // A damaged local preference behaves like an unselected city.
            }
        }
    }

    static synchronized WeatherStore open(Context context) {
        if (instance == null) instance = new WeatherStore(context.getApplicationContext());
        return instance;
    }

    static boolean isEnabled(Context context) {
        return open(context).enabled;
    }

    static void setEnabled(Context context, boolean enabled) {
        WeatherStore store = open(context);
        if (enabled == store.enabled) return;
        store.enabled = enabled;
        store.preferences.edit().putBoolean(ENABLED, enabled).apply();
        if (!enabled) {
            store.generation++;
            store.refreshing = false;
            store.failed = false;
            store.lastAttempt = 0;
        }
        store.publish();
        if (enabled && !store.observers.isEmpty()) store.refresh(false);
    }

    static String cityLabel(Context context) {
        City selected = open(context).city;
        return selected == null ? "" : selected.name;
    }

    State state() {
        return new State(enabled, city, forecast, refreshing, failed, preview);
    }

    Runnable subscribe(Consumer<State> observe) {
        observers.add(observe);
        observe.accept(state());
        return () -> observers.remove(observe);
    }

    void select(City selected) {
        if (selected == null || !selected.valid()) return;
        try {
            preferences.edit().putString(CITY, selected.toJson().toString()).apply();
        } catch (JSONException ignored) {
            return;
        }
        generation++;
        city = selected;
        forecast = cached(selected);
        refreshing = false;
        failed = false;
        lastAttempt = 0;
        publish();
        refresh(selected.approximate);
    }

    void refresh(boolean requested) {
        if (!enabled || city == null || refreshing) return;
        if (city.approximate && !requested) return;
        long now = SystemClock.elapsedRealtime();
        if (!requested && ((forecast != null && forecast.isFresh(System.currentTimeMillis())) ||
                (lastAttempt > 0 && now - lastAttempt < RETRY_INTERVAL))) return;
        if (requested && lastAttempt > 0 && now - lastAttempt < 2_000L) return;
        City location = city;
        long request = ++generation;
        lastAttempt = now;
        refreshing = true;
        failed = false;
        publish();
        remote.execute(() -> {
            String json = null;
            Forecast response = null;
            try {
                json = get(forecastAddress(location));
                response = Forecast.parse(new JSONObject(json), System.currentTimeMillis());
            } catch (IOException | JSONException ignored) {
                // The last successful forecast remains available offline.
            }
            final String raw = json;
            final Forecast result = response;
            main.post(() -> {
                if (request != generation || !enabled) return;
                refreshing = false;
                failed = result == null;
                if (result != null) {
                    forecast = result;
                    cache(location, raw, result.fetchedAt);
                }
                publish();
            });
        });
    }

    void preview(Preview mode) {
        if (preview == mode) return;
        preview = mode;
        preferences.edit().putString(PREVIEW, mode.name()).apply();
        publish();
    }

    void search(String name, Consumer<List<City>> success, Runnable error) {
        String query = name.trim();
        if (query.length() < 2 || query.length() > 100) {
            error.run();
            return;
        }
        remote.execute(() -> {
            try {
                Uri request = Uri.parse("https://geocoding-api.open-meteo.com/v1/search").buildUpon()
                        .appendQueryParameter("name", query).appendQueryParameter("count", "12")
                        .appendQueryParameter("language", "zh").appendQueryParameter("format", "json").build();
                JSONArray matches = new JSONObject(get(request)).optJSONArray("results");
                List<City> cities = new ArrayList<>();
                for (int index = 0; matches != null && index < matches.length(); index++) {
                    JSONObject match = matches.optJSONObject(index);
                    if (match == null) continue;
                    String admin = match.optString("admin1", "");
                    String country = match.optString("country", "");
                    String place = match.optString("name", "");
                    if (admin.equals(place)) admin = "";
                    String region = admin.isEmpty() ? country : country.isEmpty() ? admin : admin + " · " + country;
                    City city = new City(place, region, "", match.optDouble("latitude"), match.optDouble("longitude"));
                    if (city.valid()) cities.add(city);
                }
                main.post(() -> success.accept(cities));
            } catch (IOException | JSONException ignored) {
                main.post(error);
            }
        });
    }

    private void publish() {
        State next = state();
        for (Consumer<State> observer : new ArrayList<>(observers)) observer.accept(next);
    }

    private Forecast cached(City location) {
        String key = location.key();
        String result = preferences.getString("forecast:" + key, "");
        if (result.isEmpty()) return null;
        long at = preferences.getLong("updated:" + key, 0);
        if (at <= 0) return null;
        try {
            return Forecast.parse(new JSONObject(result), at);
        } catch (JSONException ignored) {
            return null;
        }
    }

    private void cache(City location, String response, long at) {
        String key = location.key();
        String raw = preferences.getString(CACHE_KEYS, "");
        Set<String> keys = new LinkedHashSet<>();
        keys.add(key);
        if (!raw.isEmpty()) keys.addAll(Arrays.asList(raw.split(";")));
        List<String> newest = new ArrayList<>(keys);
        SharedPreferences.Editor edit = preferences.edit();
        while (newest.size() > CACHE_LIMIT) {
            String expired = newest.remove(newest.size() - 1);
            edit.remove("forecast:" + expired).remove("updated:" + expired);
        }
        edit.putString(CACHE_KEYS, String.join(";", newest)).putString("forecast:" + key, response)
                .putLong("updated:" + key, at).apply();
    }

    private static Uri forecastAddress(City location) {
        return Uri.parse("https://api.open-meteo.com/v1/forecast").buildUpon()
                .appendQueryParameter("latitude", String.format(Locale.ROOT, "%.4f", location.latitude))
                .appendQueryParameter("longitude", String.format(Locale.ROOT, "%.4f", location.longitude))
                .appendQueryParameter("current",
                        "temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,is_day,weather_code")
                .appendQueryParameter("daily",
                        "weather_code,temperature_2m_min,temperature_2m_max,precipitation_probability_max")
                .appendQueryParameter("timezone", "auto").appendQueryParameter("forecast_days", "7")
                .appendQueryParameter("temperature_unit", "celsius").appendQueryParameter("wind_speed_unit", "kmh").build();
    }

    private static String get(Uri request) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(request.toString()).openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(7_000);
        connection.setReadTimeout(9_000);
        connection.setRequestProperty("Accept", "application/json");
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Weather request failed");
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] chunks = new byte[8_192];
                int read;
                while ((read = input.read(chunks)) != -1) {
                    if (bytes.size() + read > RESPONSE_CAP) throw new IOException("Weather response too large");
                    bytes.write(chunks, 0, read);
                }
                return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }
}
