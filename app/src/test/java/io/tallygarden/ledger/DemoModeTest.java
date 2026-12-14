package io.tallygarden.ledger;

import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public final class DemoModeTest {
    @Test public void ordinaryFilesKeepTheirNamesAndPreviewFilesAreSeparate() {
        assertEquals("ledger.sqlite", Ledger.databaseName(false));
        assertNotEquals(Ledger.databaseName(false), Ledger.databaseName(true));
        Set<String> files = new HashSet<>();
        for (String file : new String[]{"MainActivity", "ledger-display", "exchange_rates", "ledger_categories",
                "ledger_frequent_apps", "auto_booking", "calendar-weather", "bill_reminder_delivery"}) {
            assertEquals(file, DemoMode.storageName(file, false));
            assertTrue(files.add(file));
            assertTrue(files.add(DemoMode.storageName(file, true)));
        }
    }

    @Test public void presentationCopiesOnlyDisplayChoicesAndStartsOffline() {
        Map<String, Object> real = new HashMap<>();
        real.put(ReplicaSettings.THEME, "dark");
        real.put(ReplicaSettings.BASE_CURRENCY, "HKD");
        real.put(ReplicaSettings.FILM_ENABLED, false);
        real.put(ReplicaSettings.VIBRATION, false);
        real.put(ReplicaSettings.REAL_MONEY, true);
        real.put(ReplicaSettings.HIDE_AMOUNTS, true);
        Map<String, Object> expected = new HashMap<>(real);
        expected.put(ReplicaSettings.NETWORK_ENABLED, false);
        expected.put(ReplicaSettings.WEATHER_ENABLED, false);

        real.put(ReplicaSettings.NETWORK_ENABLED, true);
        real.put(ReplicaSettings.WEATHER_ENABLED, true);
        real.put(ReplicaSettings.AI_ONLINE, true);
        real.put("editor-account", 19L);
        real.put("budget_cents", 12345L);
        real.put("custom_category", "private");
        Map<String, Object> before = new HashMap<>(real);
        assertEquals(expected, DemoMode.presentationSettings(real));
        assertEquals(before, real);
    }
}
