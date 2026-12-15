package io.tallygarden.ledger;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/** Rebase the bundled fictional workbook only when a fresh set of examples is requested. */
final class DemoData {
    private static final String ASSET = "demo-ledger.json";
    private static final LocalDate REFERENCE_DAY = LocalDate.of(2026, 12, 12);
    private static final YearMonth REFERENCE_MONTH = YearMonth.from(REFERENCE_DAY);

    private DemoData() {}

    static LedgerBackup.Snapshot load(Context context, ExchangeRates rates, LocalDate today) throws IOException {
        try (InputStream source = context.getAssets().open(ASSET)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int read; (read = source.read(buffer)) != -1;) bytes.write(buffer, 0, read);
            String dated = forDate(new String(bytes.toByteArray(), StandardCharsets.UTF_8), today);
            return LedgerBackup.read(new ByteArrayInputStream(dated.getBytes(StandardCharsets.UTF_8)), rates);
        }
    }

    static LocalDate firstUnsampledDay(LocalDate today) {
        return YearMonth.from(today).atDay(REFERENCE_DAY.getDayOfMonth());
    }

    static String forDate(String source, LocalDate today) throws IOException {
        return forDate(source, today, LocalTime.now());
    }

    static String forDate(String source, LocalDate today, LocalTime now) throws IOException {
        try {
            JSONObject book = new JSONObject(source);
            long months = ChronoUnit.MONTHS.between(REFERENCE_MONTH, YearMonth.from(today));
            LocalDate firstUnsampled = firstUnsampledDay(today);
            LocalDate newestCreation = today.minusDays(1);
            YearMonth previousSample = REFERENCE_MONTH.minusMonths(1);
            JSONArray rows = book.getJSONArray("txns");
            JSONObject extension = book.optJSONObject("_shizhang");
            DatedRows dated = new DatedRows(extension == null ? null : extension.optJSONObject("txns"));
            int latestSecond = now.toSecondOfDay();
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                LocalDate day = date(row.getString("time"));
                String id = row.getString("id");
                // Today's examples are in reverse chronological order. Keep them on the actual
                // launch date, including Feb 29 and the 31st, without showing a future time.
                if (day.equals(REFERENCE_DAY)) {
                    int second = Math.min(latestSecond, LocalTime.parse(row.getString("time").substring(11)).toSecondOfDay());
                    latestSecond = Math.max(0, second - 60);
                    String stamp = today.atTime(LocalTime.ofSecondOfDay(second)).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
                    row.put("time", stamp).put("createdAt", stamp);
                    dated.add(row, today);
                    continue;
                }
                appendTransaction(dated, row, day, newestCreation, months);
                // Extend the current month's unsampled days with the closest complete month's daily examples.
                boolean extend = today.isAfter(firstUnsampled) && YearMonth.from(day).equals(previousSample)
                        && day.getDayOfMonth() >= firstUnsampled.getDayOfMonth();
                // A source month with 30 days may become a 31-day month after shifting.
                boolean missingLastDay = day.getDayOfMonth() == 31 && day.plusMonths(1).getDayOfMonth() != 31;
                if (id.startsWith("d-") && (extend || missingLastDay)) {
                    appendTransaction(dated, row, day, newestCreation, months + 1);
                }
            }
            book.put("txns", dated.rows);
            if (extension != null) extension.put("txns", dated.details);
            shiftDates(book, months, newestCreation, "since");
            JSONArray rules = book.getJSONArray("subs");
            for (int i = 0; i < rules.length(); i++) {
                JSONObject rule = rules.getJSONObject(i);
                shiftAnchor(rule, months);
                shiftDates(rule, months, newestCreation, "endDate", "createdAt");
            }
            JSONArray debts = book.getJSONArray("debts");
            for (int i = 0; i < debts.length(); i++) {
                shiftDates(debts.getJSONObject(i), months, newestCreation, "dueDate", "createdAt");
            }
            return book.toString();
        } catch (JSONException | DateTimeException invalid) {
            throw new IOException("示例账本日期无效", invalid);
        }
    }

    private static final class DatedRows {
        final JSONArray rows = new JSONArray();
        final JSONObject details = new JSONObject();
        final JSONObject originalDetails;

        DatedRows(JSONObject originalDetails) {
            this.originalDetails = originalDetails;
        }

        void add(JSONObject row, LocalDate day) throws JSONException {
            String id = row.getString("id");
            String dateId = DateTimeFormatter.BASIC_ISO_DATE.format(day);
            String datedId = id.startsWith("d-") ? "d-" + dateId + id.substring(10) : id.substring(0, id.length() - 8) + dateId;
            row.put("id", datedId);
            rows.put(row);
            // Subcategories use the external transaction ID, which changes with the date.
            if (originalDetails != null && originalDetails.has(id)) details.put(datedId, originalDetails.get(id));
        }
    }

    private static void appendTransaction(DatedRows target, JSONObject source, LocalDate original,
                                          LocalDate newestCreation, long months) throws JSONException {
        String id = source.getString("id");
        boolean daily = id.startsWith("d-");
        LocalDate day = original.plusMonths(months);
        if (day.isAfter(newestCreation) || (daily && day.getDayOfMonth() != original.getDayOfMonth())) return;
        if (months == 0 && !date(source.getString("createdAt")).isAfter(newestCreation)) {
            target.add(source, day);
            return;
        }
        JSONObject row = new JSONObject(source.toString());
        shiftDates(row, months, newestCreation, "time", "createdAt", "chargeDate");
        target.add(row, day);
    }

    private static void shiftAnchor(JSONObject rule, long months) throws JSONException {
        if (months == 0) return;
        String value = rule.getString("anchor");
        LocalDate anchor = date(value);
        YearMonth shifted = YearMonth.from(anchor).plusMonths(months);
        JSONObject cycle = rule.getJSONObject("cycle");
        int step = cycle.getInt("every") * ("year".equals(cycle.getString("unit")) ? 12 : 1);
        YearMonth candidate = shifted;
        // Use an earlier cycle of the same phase if its first shifted month drops the billing day.
        for (int i = 0; candidate.lengthOfMonth() < anchor.getDayOfMonth() && i < 12; i++) {
            candidate = candidate.minusMonths(step);
        }
        LocalDate rebased = candidate.lengthOfMonth() >= anchor.getDayOfMonth()
                ? candidate.atDay(anchor.getDayOfMonth()) : anchor.plusMonths(months);
        rule.put("anchor", rebased + value.substring(10));
    }

    private static void shiftDates(JSONObject row, long months, LocalDate newestCreation,
                                   String... fields) throws JSONException {
        for (String field : fields) {
            if (row.isNull(field)) continue;
            String value = row.getString(field);
            LocalDate original = date(value);
            LocalDate moved = original.plusMonths(months);
            if ("createdAt".equals(field) && moved.isAfter(newestCreation)) moved = newestCreation;
            if (!moved.equals(original)) row.put(field, moved + value.substring(10));
        }
    }

    private static LocalDate date(String timestamp) {
        return LocalDate.parse(timestamp.substring(0, 10));
    }
}
