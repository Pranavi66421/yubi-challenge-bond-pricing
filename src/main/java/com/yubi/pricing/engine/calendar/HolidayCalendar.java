package com.yubi.pricing.engine.calendar;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable business-day calendar supporting weekend detection and custom market holidays.
 */
public final class HolidayCalendar {

    private final String name;
    private final Set<LocalDate> holidays;

    public HolidayCalendar(String name, Set<LocalDate> holidays) {
        this.name = Objects.requireNonNull(name, "calendar name must not be null");
        this.holidays = holidays == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new HashSet<>(holidays));
    }

    public static HolidayCalendar weekendsOnly() {
        return new HolidayCalendar("WEEKENDS_ONLY", Collections.emptySet());
    }

    public static HolidayCalendar of(String name, Set<LocalDate> holidays) {
        return new HolidayCalendar(name, holidays);
    }

    public String getName() {
        return name;
    }

    public Set<LocalDate> getHolidays() {
        return holidays;
    }

    public boolean isBusinessDay(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        DayOfWeek dow = date.getDayOfWeek();
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
            return false;
        }
        return !holidays.contains(date);
    }

    public LocalDate adjust(LocalDate date, BusinessDayConvention convention) {
        Objects.requireNonNull(date, "date must not be null");
        Objects.requireNonNull(convention, "convention must not be null");

        return switch (convention) {
            case UNADJUSTED -> date;
            case FOLLOWING -> moveForward(date);
            case PRECEDING -> moveBackward(date);
            case MODIFIED_FOLLOWING -> {
                LocalDate adjusted = moveForward(date);
                if (adjusted.getMonth() != date.getMonth()) {
                    yield moveBackward(date);
                }
                yield adjusted;
            }
        };
    }

    private LocalDate moveForward(LocalDate date) {
        LocalDate current = date;
        while (!isBusinessDay(current)) {
            current = current.plusDays(1);
        }
        return current;
    }

    private LocalDate moveBackward(LocalDate date) {
        LocalDate current = date;
        while (!isBusinessDay(current)) {
            current = current.minusDays(1);
        }
        return current;
    }
}
