package io.tallygarden.ledger;

import org.junit.Test;

import java.time.LocalDate;
import java.time.YearMonth;

import static org.junit.Assert.*;

public final class PickerDatesTest {
    private final LocalDate min = LocalDate.of(2023, 3, 10);
    private final LocalDate max = LocalDate.of(2026, 6, 12);
    private final LocalDate leap = LocalDate.of(2024, 2, 29);
    private final PickerDates dates = new PickerDates(leap, min, max);

    @Test public void manualInputRejectsInvalidDatesWithoutRounding() {
        assertEquals(leap, PickerDates.parse("2024/2/29"));
        assertEquals(leap, PickerDates.parse(" 2024-02-29 "));
        assertEquals(leap, PickerDates.parse("20240229"));
        for (String input : new String[]{"", "2024/0/29", "20230229", "2023/2/29", "2024-04-31",
                "2024/01/00", "2024-02/29", "2024/002/29", "2024/2/29x"}) {
            assertNull(input, PickerDates.parse(input));
        }
    }

    @Test public void partialMonthsRespectBothBoundaries() {
        assertTrue(dates.allows(min));
        assertTrue(dates.allows(max));
        assertFalse(dates.allows(min.minusDays(1)));
        assertFalse(dates.allows(max.plusDays(1)));
        assertTrue(dates.allows(YearMonth.from(min)));
        assertTrue(dates.allows(YearMonth.from(max)));
        assertFalse(dates.allows(YearMonth.from(min).minusMonths(1)));
        assertFalse(dates.allows(YearMonth.from(max).plusMonths(1)));
    }

    @Test public void navigatingYearsDoesNotCommitAndKeepsCalendarReachable() {
        dates.browse(YearMonth.of(2023, 2));
        assertEquals(YearMonth.from(min), dates.month);
        dates.browse(YearMonth.of(2026, 11));
        assertEquals(YearMonth.from(max), dates.month);
        assertEquals(leap, dates.selected);
    }

    @Test public void selectingMonthPreservesDayOrClampsToLastAvailableDay() {
        dates.selectMonth(YearMonth.of(2025, 2));
        assertEquals(LocalDate.of(2025, 2, 28), dates.selected);
        dates.selectMonth(YearMonth.of(2026, 6));
        assertEquals(max, dates.selected);
        dates.select(LocalDate.of(2024, 5, 1));
        dates.selectMonth(YearMonth.of(2023, 3));
        assertEquals(min, dates.selected);
    }
}
