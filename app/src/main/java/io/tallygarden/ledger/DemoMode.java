package io.tallygarden.ledger;

import android.content.Context;
import android.content.SharedPreferences;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** A presentation session has its own workbook and preferences, independent of first-run examples. */
final class DemoMode {
    private static final String MODE_FILE = "ledger_demo_mode", ENABLED = "enabled";
    private static final String SETTINGS = "MainActivity";
    private static final Object SWITCH = new Object();
    private static boolean prepared;

    private DemoMode() {}

    private static SharedPreferences control(Context context) {
        return context.getApplicationContext().getSharedPreferences(MODE_FILE, Context.MODE_PRIVATE);
    }

    static boolean enabled(Context context) {
        // Readers continue using the previous workbook while the next one is prepared off-thread.
        synchronized (SWITCH) {
            return control(context).getBoolean(ENABLED, false);
        }
    }

    static String storageName(Context context, String name) {
        return storageName(name, enabled(context));
    }

    static String storageName(String name, boolean demo) {
        return demo ? "demo_" + name : name;
    }

    static SharedPreferences storage(Context context, String name) {
        return storage(context, name, enabled(context));
    }

    static SharedPreferences storage(Context context, String name, boolean demo) {
        return context.getApplicationContext().getSharedPreferences(storageName(name, demo), Context.MODE_PRIVATE);
    }

    // Called by the worker. A cancelled activity can abandon this step without changing the active book.
    static synchronized void prepare(Context context) {
        if (enabled(context)) throw new IllegalStateException("示例账本已打开");
        prepared = false;
        for (String file : new String[]{"ledger-display", "exchange_rates", "ledger_categories",
                "ledger_frequent_apps", "auto_booking", "calendar-weather", "assistant_transport",
                "assistant_credentials"}) {
            if (!storage(context, file, true).edit().clear().commit()) {
                throw new IllegalStateException("无法重置示例设置");
            }
        }
        SharedPreferences.Editor settings = storage(context, SETTINGS, true).edit().clear();
        Map<String, ?> original = storage(context, SETTINGS, false).getAll();
        for (Map.Entry<String, Object> item : presentationSettings(original).entrySet()) {
            if (item.getValue() instanceof Boolean) settings.putBoolean(item.getKey(), (Boolean) item.getValue());
            else settings.putString(item.getKey(), (String) item.getValue());
        }
        if (!settings.commit()) throw new IllegalStateException("无法保存示例设置");
        Ledger.prepareDemo(context, LocalDate.now());
        prepared = true;
    }

    static Map<String, Object> presentationSettings(Map<String, ?> source) {
        Map<String, Object> values = new HashMap<>();
        for (String key : new String[]{ReplicaSettings.THEME, ReplicaSettings.BASE_CURRENCY}) {
            if (source.get(key) instanceof String) values.put(key, source.get(key));
        }
        for (String key : new String[]{ReplicaSettings.REAL_MONEY, ReplicaSettings.FILM_ENABLED,
                ReplicaSettings.VIBRATION, ReplicaSettings.HIDE_AMOUNTS}) {
            if (source.get(key) instanceof Boolean) values.put(key, source.get(key));
        }
        values.put(ReplicaSettings.WEATHER_ENABLED, false);
        values.put(ReplicaSettings.NETWORK_ENABLED, false);
        return values;
    }

    // Called only after the activity confirms it still owns the transition.
    static synchronized void setEnabled(Context context, boolean next) {
        synchronized (SWITCH) {
            SharedPreferences state = control(context);
            boolean previous = state.getBoolean(ENABLED, false);
            if (previous == next) return;
            if (next && !prepared) throw new IllegalStateException("示例账本尚未准备好");
            prepared = false;
            if (!state.edit().putBoolean(ENABLED, next).commit()) {
                // Android changes the in-memory value even when a disk commit fails.
                state.edit().putBoolean(ENABLED, previous).apply();
                throw new IllegalStateException("无法保存示例模式状态");
            }
        }
    }
}
