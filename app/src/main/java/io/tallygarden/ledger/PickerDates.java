package io.tallygarden.ledger;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Locale;

/** The month being viewed can change independently of the date being confirmed. */
final class PickerDates {
    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("uuuu/M/d", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT);
    final LocalDate min, max;
    LocalDate selected;
    YearMonth month;

    PickerDates(LocalDate initial, LocalDate min, LocalDate max) {
        if (min.isAfter(max)) throw new IllegalArgumentException("Invalid date range");
        this.min = min;
        this.max = max;
        select(initial);
    }

    boolean allows(LocalDate date) {
        return !date.isBefore(min) && !date.isAfter(max);
    }

    boolean allows(YearMonth value) {
        return !value.atEndOfMonth().isBefore(min) && !value.atDay(1).isAfter(max);
    }

    void browse(YearMonth value) {
        if (value.atEndOfMonth().isBefore(min)) month = YearMonth.from(min);
        else if (value.atDay(1).isAfter(max)) month = YearMonth.from(max);
        else month = value;
    }

    void select(LocalDate date) {
        selected = date.isBefore(min) ? min : date.isAfter(max) ? max : date;
        month = YearMonth.from(selected);
    }

    void selectMonth(YearMonth value) {
        select(value.atDay(Math.min(value.lengthOfMonth(), selected.getDayOfMonth())));
    }

    static LocalDate parse(String input) {
        String value = input.trim();
        try {
            if (value.matches("[0-9]{8}")) return LocalDate.parse(value, DateTimeFormatter.BASIC_ISO_DATE);
            if (value.matches("[0-9]{4}([/-])[0-9]{1,2}\\1[0-9]{1,2}")) {
                return LocalDate.parse(value.replace('-', '/'), INPUT);
            }
        } catch (DateTimeParseException ignored) {
            // Dates such as February 30 must not roll over into a different month.
        }
        return null;
    }
}
