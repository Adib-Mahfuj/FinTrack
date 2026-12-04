package com.adib.fintrack.util;

import com.adib.fintrack.entity.RecurrenceFrequency;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * Date arithmetic of recurring rules. Every occurrence is counted from the start date, never from the
 * previous occurrence: a monthly rule that starts on 31 January runs on 28 February and again on 31 March.
 * LocalDate.plusMonths/plusYears already move a missing day (30/31 February, 29 February) to the last
 * day of the month.
 */
public final class RecurrenceSchedule {

    private RecurrenceSchedule() {
    }

    // The occurrence with the given index (0 = the start date)
    public static LocalDate occurrence(LocalDate start, RecurrenceFrequency frequency, long index) {
        return switch (frequency) {
            case WEEKLY -> start.plusWeeks(index);
            case MONTHLY -> start.plusMonths(index);
            case YEARLY -> start.plusYears(index);
        };
    }

    // The occurrence after the given one; current must itself be an occurrence of the schedule
    public static LocalDate next(LocalDate start, RecurrenceFrequency frequency, LocalDate current) {
        return occurrence(start, frequency, indexOf(start, frequency, current) + 1);
    }

    // The first occurrence on or after the given date
    public static LocalDate firstOnOrAfter(LocalDate start, RecurrenceFrequency frequency, LocalDate date) {
        if (!date.isAfter(start)) {
            return start;
        }

        long index = switch (frequency) {
            case WEEKLY -> (ChronoUnit.DAYS.between(start, date) + 6) / 7;
            case MONTHLY -> monthsBetween(start, date);
            case YEARLY -> date.getYear() - start.getYear();
        };
        LocalDate candidate = occurrence(start, frequency, index);
        return candidate.isBefore(date) ? occurrence(start, frequency, index + 1) : candidate;
    }

    private static long indexOf(LocalDate start, RecurrenceFrequency frequency, LocalDate current) {
        return switch (frequency) {
            case WEEKLY -> ChronoUnit.DAYS.between(start, current) / 7;
            case MONTHLY -> monthsBetween(start, current);
            case YEARLY -> current.getYear() - start.getYear();
        };
    }

    // Calendar months between two dates, ignoring the day (ChronoUnit.MONTHS would return 0 for 31 Jan -> 28 Feb)
    private static long monthsBetween(LocalDate from, LocalDate to) {
        return (to.getYear() - from.getYear()) * 12L + (to.getMonthValue() - from.getMonthValue());
    }
}