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
        double expected = (184.0 / 365.0) + (182.0 / 366.0);

        BigDecimal actual = DayCountConvention.ACT_ACT_ISDA.yearFraction(start, end);
        assertThat(actual.doubleValue()).isCloseTo(expected, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void actActIcmaRegularAndShortStubPeriods() {
        // Regular semi-annual period [2025-01-15, 2025-07-15] -> 1 / 2 = 0.5000
        LocalDate regStart = LocalDate.of(2025, 1, 15);
        LocalDate regEnd = LocalDate.of(2025, 7, 15);
        BigDecimal regular = DayCountConvention.ACT_ACT_ICMA.yearFraction(regStart, regEnd, regStart, regEnd, 2);
        assertThat(regular.doubleValue()).isCloseTo(0.5, org.assertj.core.data.Offset.offset(1e-12));

        // Short stub [2025-01-15, 2025-04-15] (90 days) with notional ref [2024-10-15, 2025-04-15] (182 days), freq=2
        LocalDate stubEnd = LocalDate.of(2025, 4, 15);
        LocalDate notionalStart = LocalDate.of(2024, 10, 15);
        BigDecimal stub = DayCountConvention.ACT_ACT_ICMA.yearFraction(regStart, stubEnd, notionalStart, stubEnd, 2);
        assertThat(stub.doubleValue()).isCloseTo(90.0 / (2.0 * 182.0), org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void actActIcmaRejectsMissingOrInvalidReferencePeriod() {
        LocalDate d1 = LocalDate.of(2025, 1, 15);
        LocalDate d2 = LocalDate.of(2025, 7, 15);

        assertThatThrownBy(() -> DayCountConvention.ACT_ACT_ICMA.yearFraction(d1, d2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DayCountConvention.ACT_ACT_ICMA.yearFraction(d1, d2, null, d2, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DayCountConvention.ACT_ACT_ICMA.yearFraction(d1, d2, d2, d1, 2))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DayCountConvention.ACT_ACT_ICMA.yearFraction(d1, d2, d1, d2, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void thirty360UsAndEurobondBasis() {
        LocalDate start = LocalDate.of(2025, 1, 31);
        LocalDate end = LocalDate.of(2025, 3, 31);

        BigDecimal us = DayCountConvention.THIRTY_360_US.yearFraction(start, end);
        BigDecimal eu = DayCountConvention.THIRTY_E_360.yearFraction(start, end);
        assertThat(us.doubleValue()).isCloseTo(60.0 / 360.0, org.assertj.core.data.Offset.offset(1e-12));
        assertThat(eu.doubleValue()).isCloseTo(60.0 / 360.0, org.assertj.core.data.Offset.offset(1e-12));
    }

    @Test
    void modifiedFollowingRollsBackAtMonthEnd() {
        LocalDate satJan31 = LocalDate.of(2026, 1, 31);
        HolidayCalendar cal = HolidayCalendar.weekendsOnly();

        assertThat(cal.adjust(satJan31, BusinessDayConvention.FOLLOWING))
                .isEqualTo(LocalDate.of(2026, 2, 2));
        assertThat(cal.adjust(satJan31, BusinessDayConvention.MODIFIED_FOLLOWING))
                .isEqualTo(LocalDate.of(2026, 1, 30));
    }

    @Test
    void customHolidaySkippedByCalendar() {
        LocalDate republicDay = LocalDate.of(2026, 1, 26);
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
