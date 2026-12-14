package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Stores the value of one currency unit in CNY. Ledger entries retain the conversion used when booked. */
final class ExchangeRates {
    static final String[] FIAT = {"CNY", "USD", "EUR", "GBP", "HKD", "TWD", "JPY", "KRW", "CAD", "TRY"};
    static final String[] ASSETS = {"USDT", "USDC", "BTC", "ETH", "SOL", "BNB"};

    private static final String ENDPOINT = "https://open.er-api.com/v6/latest/CNY";
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private final SharedPreferences preferences;

    ExchangeRates(Context context) {
        this(context, DemoMode.enabled(context));
    }

    ExchangeRates(Context context, boolean demo) {
        preferences = DemoMode.storage(context, "exchange_rates", demo);
    }

    BigDecimal rate(String code) {
        if ("CNY".equals(code)) return BigDecimal.ONE;
        String saved = preferences.getString("manual_" + code, preferences.getString("market_" + code, ""));
        if (!saved.isEmpty()) return new BigDecimal(saved);
        return reference(code);
    }

    boolean hasRate(String code) {
        return rate(code) != null;
    }

    BigDecimal relative(String code, String base) {
        BigDecimal value = rate(code);
        BigDecimal baseValue = rate(base);
        return value == null || baseValue == null ? null : value.divide(baseValue, MathContext.DECIMAL128);
    }

    long convert(long cents, String from, String to) {
        if (from.equals(to)) return cents;
        BigDecimal value = relative(from, to);
        if (value == null) throw new IllegalArgumentException("请先设置 " + (hasRate(from) ? to : from) + " 的汇率");
        return BigDecimal.valueOf(cents).multiply(value).setScale(0, RoundingMode.HALF_EVEN).longValueExact();
    }

    BigDecimal exactCny(long nativeCents, String currency, long recordedCny) {
        BigDecimal quote = rate(currency);
        if (quote == null) return BigDecimal.valueOf(recordedCny);
        return BigDecimal.valueOf(nativeCents).multiply(quote);
    }

    long displayCents(BigDecimal cnyCents, String currency) {
        BigDecimal quote = rate(currency);
        if (quote == null) throw new IllegalArgumentException("请先设置 " + currency + " 的汇率");
        return cnyCents.divide(quote, 0, RoundingMode.HALF_EVEN).longValueExact();
    }

    void setManual(String code, String base, String value) {
        if (code.equals(base)) throw new IllegalArgumentException("当前币种为汇率基准");
        boolean anchor = "CNY".equals(code);
        String key = "manual_" + (anchor ? base : code);
        if (value.trim().isEmpty()) {
            preferences.edit().remove(key).apply();
            return;
        }
        BigDecimal input;
        try {
            input = new BigDecimal(value.trim());
        } catch (NumberFormatException error) {
            throw new IllegalArgumentException("请输入大于零的汇率");
        }
        if (input.signum() <= 0 || input.scale() > 12 || input.precision() > 20
                || input.compareTo(new BigDecimal("1000000000")) > 0) {
            throw new IllegalArgumentException("请输入有效汇率，最多 12 位小数");
        }
        BigDecimal baseRate = rate(base);
        if (baseRate == null) throw new IllegalArgumentException("请先设置本位币的汇率");
        BigDecimal cnyPerUnit = anchor ? BigDecimal.ONE.divide(input, MathContext.DECIMAL128) : input.multiply(baseRate);
        preferences.edit().putString(key, cnyPerUnit.stripTrailingZeros().toPlainString()).apply();
    }

    String updatedLabel() {
        String date = preferences.getString("market_date", "");
        return date.isEmpty() ? "内置参考汇率" : date;
    }

    String sourceLabel() {
        String source = preferences.getString("market_source", "");
        switch (source) {
            case "manual": return "手动";
            case "backup": return "备份";
            case "": return preferences.contains("market_date") ? "" : "内置";
            default: return source;
        }
    }

    String rateLabel(String code, String base) {
        BigDecimal quote = relative(code, base);
        if (quote == null) return "未设置";
        return formatQuote(quote);
    }

    static String formatQuote(BigDecimal quote) {
        BigDecimal magnitude = quote.abs();
        int places = magnitude.compareTo(BigDecimal.valueOf(1000)) >= 0 ? 0
                : magnitude.compareTo(BigDecimal.valueOf(100)) >= 0 ? 2
                : magnitude.compareTo(BigDecimal.valueOf(.2)) >= 0 ? 3 : 4;
        BigDecimal rounded = quote.setScale(places, RoundingMode.HALF_UP);
        if (rounded.signum() == 0 && quote.signum() != 0) return quote.stripTrailingZeros().toPlainString();
        return String.format(Locale.US, "%,." + places + "f", rounded);
    }

    JSONObject archive(String base) throws org.json.JSONException {
        JSONObject values = new JSONObject();
        JSONArray manual = new JSONArray();
        for (String[] group : new String[][]{FIAT, ASSETS}) {
            for (String code : group) {
                BigDecimal converted = relative(code, base);
                if (converted != null) values.put(code, converted);
                if (preferences.contains("manual_" + code)) manual.put(code);
            }
        }
        return new JSONObject().put("base", base).put("toBase", values)
                .put("updatedAt", preferences.getString("market_date", ""))
                .put("source", preferences.getString("market_source",
                        preferences.contains("market_date") ? "backup" : "内置"))
                .put("replicaManual", manual);
    }

    void restore(JSONObject envelope) {
        if (envelope == null) return;
        JSONObject values = envelope.optJSONObject("toBase");
        if (values == null) return;
        String base = envelope.optString("base", "CNY");
        BigDecimal cnyInBase = "CNY".equals(base) ? BigDecimal.ONE : quote(values, "CNY");
        if (cnyInBase == null) return;
        JSONArray manual = envelope.optJSONArray("replicaManual");
        SharedPreferences.Editor edit = preferences.edit();
        for (String[] group : new String[][]{FIAT, ASSETS}) {
            for (String code : group) {
                if ("CNY".equals(code)) continue;
                BigDecimal represented = code.equals(base) ? BigDecimal.ONE : quote(values, code);
                if (represented == null) continue;
                boolean override = !isFiat(code);
                if (manual != null) {
                    for (int i = 0; i < manual.length(); i++) if (code.equals(manual.optString(i))) override = true;
                } else if ("manual".equals(envelope.optString("source"))) {
                    override = true;
                }
                edit.remove("manual_" + code);
                edit.putString((override ? "manual_" : "market_") + code,
                        represented.divide(cnyInBase, MathContext.DECIMAL128).stripTrailingZeros().toPlainString());
            }
        }
        String date = envelope.optString("updatedAt", "");
        if (date.length() >= 10 && date.substring(0, 10).matches("\\d{4}-\\d{2}-\\d{2}")) {
            edit.putString("market_date", date.substring(0, 10));
        } else edit.remove("market_date");
        String source = envelope.optString("source", "").trim();
        if (!source.isEmpty() && source.length() <= 48) edit.putString("market_source", source);
        else edit.remove("market_source");
        edit.apply();
    }

    private static BigDecimal quote(JSONObject values, String code) {
        try {
            BigDecimal value = new BigDecimal(values.optString(code));
            if (value.signum() <= 0 || value.precision() > 26 || Math.abs((long) value.scale()) > 24) return null;
            return value;
        } catch (NumberFormatException malformed) {
            return null;
        }
    }

    void refresh(Consumer<String> success, Consumer<String> failure) {
        Handler main = new Handler(Looper.getMainLooper());
        WORKER.execute(() -> {
            try {
                String result = retrieve();
                main.post(() -> success.accept(result));
            } catch (Exception error) {
                main.post(() -> failure.accept("汇率暂时无法更新，仍使用已保存的汇率"));
            }
        });
    }

    private String retrieve() throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(ENDPOINT).openConnection();
        connection.setConnectTimeout(8000);
        connection.setReadTimeout(8000);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) throw new IOException("Exchange rate request failed");
            try (InputStream input = connection.getInputStream()) {
                MarketRates rates = parseMarketRates(new JSONObject(readBody(input, 128 * 1024)));
                SharedPreferences.Editor update = preferences.edit();
                for (Map.Entry<String, BigDecimal> item : rates.quotes.entrySet()) {
                    update.putString("market_" + item.getKey(), item.getValue().stripTrailingZeros().toPlainString());
                }
                update.putString("market_date", rates.date.toString()).putString("market_source", "ExchangeRate-API").apply();
                return "汇率已更新 · " + rates.quotes.size() + " 种货币";
            }
        } finally {
            connection.disconnect();
        }
    }

    static MarketRates parseMarketRates(JSONObject response) throws IOException, org.json.JSONException {
        if (!"success".equals(response.optString("result")) || !"CNY".equals(response.optString("base_code"))) {
            throw new IOException("Unusable rate response");
        }
        long updateTime = response.optLong("time_last_update_unix", 0);
        if (updateTime <= 0) throw new IOException("No update date was returned");
        LocalDate date = Instant.ofEpochSecond(updateTime).atOffset(ZoneOffset.UTC).toLocalDate();
        JSONObject returned = response.getJSONObject("rates");
        Map<String, BigDecimal> quotes = new LinkedHashMap<>();
        for (String code : FIAT) {
            if ("CNY".equals(code)) continue;
            BigDecimal reverse = quote(returned, code);
            if (reverse != null) {
                BigDecimal rate = BigDecimal.ONE.divide(reverse, 14, RoundingMode.HALF_EVEN);
                if (rate.signum() > 0) quotes.put(code, rate);
            }
        }
        if (quotes.isEmpty()) throw new IOException("No supported quotes were returned");
        return new MarketRates(date, quotes);
    }

    static final class MarketRates {
        final LocalDate date;
        final Map<String, BigDecimal> quotes;

        MarketRates(LocalDate date, Map<String, BigDecimal> quotes) {
            this.date = date;
            this.quotes = quotes;
        }
    }

    static String readBody(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int length;
        while ((length = input.read(buffer)) != -1) {
            if (bytes.size() + length > maxBytes) throw new IOException("Response exceeds size limit");
            bytes.write(buffer, 0, length);
        }
        return new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    static boolean isFiat(String code) {
        for (String supported : FIAT) if (supported.equals(code)) return true;
        return false;
    }

    static boolean supports(String code) {
        if (isFiat(code)) return true;
        for (String supported : ASSETS) if (supported.equals(code)) return true;
        return false;
    }

    static String currencyName(String code) {
        switch (code) {
            case "CNY": return "人民币";
            case "USD": return "美元";
            case "EUR": return "欧元";
            case "GBP": return "英镑";
            case "HKD": return "港币";
            case "TWD": return "新台币";
            case "JPY": return "日元";
            case "KRW": return "韩元";
            case "CAD": return "加拿大元";
            case "TRY": return "土耳其里拉";
            case "USDT": return "泰达币";
            case "USDC": return "USD Coin";
            case "BTC": return "比特币";
            case "ETH": return "以太坊";
            case "SOL": return "Solana";
            case "BNB": return "币安币";
            default: return code;
        }
    }

    static String symbol(String code) {
        switch (code) {
            case "CNY": return "¥";
            case "USD": return "$";
            case "EUR": return "€";
            case "GBP": return "£";
            case "HKD": return "HK$";
            case "TWD": return "NT$";
            case "JPY": return "JP¥";
            case "KRW": return "₩";
            case "CAD": return "CA$";
            case "TRY": return "₺";
            default: return code + " ";
        }
    }

    static String format(long cents, String code) {
        return (cents < 0 ? "−" : "") + symbol(code) + String.format(Locale.US, "%,.2f", BigDecimal.valueOf(cents, 2).abs());
    }

    private static BigDecimal reference(String code) {
        String value;
        switch (code) {
            case "USD": value = "6.675"; break;
            case "EUR": value = "7.720"; break;
            case "GBP": value = "8.860"; break;
            case "HKD": value = "0.858"; break;
            case "TWD": value = "0.202"; break;
            case "JPY": value = "0.0445"; break;
            case "KRW": value = "0.00508"; break;
            case "CAD": value = "4.69"; break;
            case "TRY": value = "0.13093"; break;
            default: return null;
        }
        return new BigDecimal(value);
    }
}
