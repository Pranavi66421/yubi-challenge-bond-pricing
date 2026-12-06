package com.yubi.pricing.engine;

import com.yubi.pricing.engine.calendar.BusinessDayConvention;
import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.daycount.DayCountConvention;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DayCountAndCalendarTest {

    @Test
    void act360AndAct365ExactFractions() {
        LocalDate start = LocalDate.of(2025, 1, 1);
        LocalDate end = LocalDate.of(2025, 7, 1); // 181 days in non-leap year

        BigDecimal act360 = DayCountConvention.ACT_360.yearFraction(start, end);
        BigDecimal act365 = DayCountConvention.ACT_365F.yearFraction(start, end);

        assertThat(act360.doubleValue()).isCloseTo(181.0 / 360.0, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(act365.doubleValue()).isCloseTo(181.0 / 365.0, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void actActIsdaSplitsAcrossLeapAndNonLeapYears() {
        LocalDate start = LocalDate.of(2023, 7, 1);
        LocalDate end = LocalDate.of(2024, 7, 1);
        // 2023: 184 days / 365; 2024 (leap): 182 days / 366
        double expected = (184.0 / 365.0) + (182.0 / 366.0);

        BigDecimal actual = DayCountConvention.ACT_ACT_ISDA.yearFraction(start, end);
        assertThat(actual.doubleValue()).isCloseTo(expected, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void thirty360UsHandlesEndOfMonth31() {
        LocalDate start = LocalDate.of(2025, 1, 31);
        LocalDate end = LocalDate.of(2025, 3, 31);

        // d1=31->30, d2=31->30 => 60/360 = 1/6
        BigDecimal actual = DayCountConvention.THIRTY_360_US.yearFraction(start, end);
        assertThat(actual.doubleValue()).isCloseTo(60.0 / 360.0, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void modifiedFollowingRollsBackAtMonthEnd() {
        // 2026-01-31 is Saturday; Following would be Feb 2 (next month), so Modified Following -> Friday Jan 30
        LocalDate satJan31 = LocalDate.of(2026, 1, 31);
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();

        assertThat(cal.adjust(satJan31, BusinessDayConvention.FOLLOWING))
                .isEqualTo(LocalDate.of(2026, 2, 2));
        assertThat(cal.adjust(satJan31, BusinessDayConvention.MODIFIED_FOLLOWING))
                .isEqualTo(LocalDate.of(2026, 1, 30));
    }

    @Test
    void customHolidaySkippedByCalendar() {
        LocalDate republicDay = LocalDate.of(2026, 1, 26); // Monday
        HolidayCalendar cal = HolidayCalendar.of("IN", Set.of(republicDay));

        assertThat(cal.isBusinessDay(republicDay)).isFalse();
        assertThat(cal.adjust(republicDay, BusinessDayConvention.FOLLOWING))
                .isEqualTo(LocalDate.of(2026, 1, 27));
    }

    @Test
    void endBeforeStartThrows() {
        LocalDate d1 = LocalDate.of(2026, 5, 1);
        LocalDate d2 = LocalDate.of(2026, 4, 1);
        assertThatThrownBy(() -> DayCountConvention.ACT_365F.yearFraction(d1, d2))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
