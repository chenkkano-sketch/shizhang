package io.tallygarden.ledger;

import org.json.JSONObject;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;

public final class LedgerBackupTest {
    private static final String BACKUP = "{\"version\":3,\"subs\":[],"
            + "\"methods\":[{\"id\":\"shizhang-method-1\",\"name\":\"日常\",\"balance\":42.01}],"
            + "\"txns\":[{\"id\":\"shizhang-txn-1\",\"accountId\":\"shizhang-method-1\","
            + "\"type\":\"expense\",\"amount\":12.30,\"time\":\"2026-01-02T08:10:00\",\"merchant\":\"面馆\"},"
            + "{\"id\":\"shizhang-txn-2\",\"accountId\":\"shizhang-method-1\","
            + "\"type\":\"income\",\"amount\":5.06,\"time\":\"2026-01-02T09:00:00\"}],"
            + "\"_shizhang\":{\"version\":1,\"txns\":{\"shizhang-txn-1\":"
            + "{\"base\":-1230,\"native\":-1230,\"account\":-1230,\"category\":\"早餐\",\"note\":\"豆浆和面\"}}}}";

    private static LedgerBackup.Snapshot read(String json) throws IOException {
        return LedgerBackup.readWithRates(new ByteArrayInputStream(json.getBytes(UTF_8)), code -> null);
    }

    private static String write(LedgerBackup.Snapshot snapshot) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LedgerBackup.write(output, snapshot);
        return new String(output.toByteArray(), UTF_8);
    }

    @Test public void preservesLegacyExtensionAndOriginalReceiptThroughRoundTrip() throws Exception {
        String exported = write(read(BACKUP));
        JSONObject root = new JSONObject(exported);
        assertEquals(3, root.getInt("version"));
        assertFalse(root.has("_shizhangSourceRows"));
        JSONObject extension = root.getJSONObject("_shizhang");
        assertEquals(1, extension.getInt("version"));
        assertEquals(-1230L, extension.getJSONObject("txns").getJSONObject("shizhang-txn-1").getLong("native"));
        assertEquals("面馆", root.getJSONArray("txns").getJSONObject(0).getString("merchant"));

        LedgerBackup.Snapshot restored = read(exported);
        assertEquals(1, restored.accounts.size());
        assertEquals(4201L, restored.accounts.get(0).opening);
        assertEquals(2, restored.entries.size());
        Ledger.Entry expense = restored.entries.get(0);
        assertEquals(restored.accounts.get(0).id, expense.account);
        assertEquals("早餐", expense.category);
        assertEquals("豆浆和面", expense.note);
        assertEquals(-1230L, expense.cents);
        assertEquals(-1230L, expense.accountCents);
        assertEquals(506L, restored.entries.get(1).cents);
    }

    @Test public void readsEarlierVersionsWithoutExtension() throws Exception {
        JSONObject legacy = new JSONObject(BACKUP);
        legacy.remove("_shizhang");
        for (int version = 1; version <= 2; version++) {
            legacy.put("version", version);
            LedgerBackup.Snapshot restored = read(write(read(legacy.toString())));
            assertEquals(-1230L, restored.entries.get(0).cents);
            assertEquals(506L, restored.entries.get(1).cents);
        }
    }

    @Test public void independentBackupsMayReuseAccountAndTransactionIds() throws Exception {
        LedgerBackup.Snapshot first = read(BACKUP);
        LedgerBackup.Snapshot second = read(BACKUP.replace("日常", "旅行")
                .replace("面馆", "茶馆").replace("5.06", "9.87"));
        String firstJson = write(first);
        String secondJson = write(second);
        LedgerBackup.Snapshot restoredFirst = read(firstJson);
        LedgerBackup.Snapshot restoredSecond = read(secondJson);
        assertEquals("日常", restoredFirst.accounts.get(0).name);
        assertEquals("旅行", restoredSecond.accounts.get(0).name);
        assertEquals(506L, restoredFirst.entries.get(1).cents);
        assertEquals(987L, restoredSecond.entries.get(1).cents);
        assertEquals("面馆", new JSONObject(firstJson).getJSONArray("txns").getJSONObject(0).getString("merchant"));
        assertEquals("茶馆", new JSONObject(secondJson).getJSONArray("txns").getJSONObject(0).getString("merchant"));
    }

    @Test public void rejectsTruncatedFilesUnknownVersionsAndDuplicateIdsWithinOneFile() {
        assertThrows(IOException.class, () -> read(BACKUP.substring(0, BACKUP.length() - 1)));
        assertThrows(IOException.class, () -> read(BACKUP.replace("\"version\":3", "\"version\":4")));
        assertThrows(IOException.class, () -> read(BACKUP.replace("\"version\":1", "\"version\":2")));
        assertThrows(IOException.class, () -> read(BACKUP.replace("shizhang-txn-2", "shizhang-txn-1")));
    }
}
