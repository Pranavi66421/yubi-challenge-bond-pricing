package com.yubi.pricing.api.dto;

import com.yubi.pricing.engine.calendar.BusinessDayConvention;
import com.yubi.pricing.engine.daycount.DayCountConvention;
import com.yubi.pricing.engine.model.AmortizationRule;
import com.yubi.pricing.engine.model.BondTermSheet;
import com.yubi.pricing.engine.model.CouponFrequency;
import com.yubi.pricing.engine.model.CouponType;
import com.yubi.pricing.engine.model.DemandPoint;
import com.yubi.pricing.engine.model.StepUpRule;
import com.yubi.pricing.engine.model.YieldCurve;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

public final class PricingDtos {

    private PricingDtos() {
    }

    public record TenorPointDto(
            @NotNull @DecimalMin("0.0") BigDecimal tenorYears,
            @NotNull BigDecimal zeroRate
    ) {
        public YieldCurve.TenorRate toDomain() {
            return new YieldCurve.TenorRate(tenorYears, zeroRate);
        }
    }

    public record YieldCurveDto(
            @NotNull LocalDate valuationDate,
            @NotEmpty @Valid List<TenorPointDto> points
    ) {
        public YieldCurve toDomain() {
            return new YieldCurve(valuationDate, points.stream().map(TenorPointDto::toDomain).toList());
        }
    }

    public record BondTermSheetDto(
            @NotBlank String isin,
            @NotNull @DecimalMin(value = "0.0001") BigDecimal faceValue,
            @NotNull @DecimalMin("0.0") BigDecimal annualCouponRate,
            @NotNull CouponType couponType,
            @NotNull CouponFrequency frequency,
            @NotNull DayCountConvention dayCount,
            @NotNull BusinessDayConvention businessDayConvention,
            @NotNull LocalDate issueDate,
            @NotNull LocalDate maturityDate,
            LocalDate firstCouponDate,
            BigDecimal floatingSpreadBps,
            BigDecimal referenceIndexRate,
            BigDecimal creditSpreadBps,
            List<StepUpRule> stepUpRules,
            List<AmortizationRule> amortizationRules
    ) {
        public BondTermSheet toDomain() {
            return new BondTermSheet(
                    isin,
                    faceValue,
                    annualCouponRate,
                    couponType,
                    frequency,
                    dayCount,
                    businessDayConvention,
                    issueDate,
                    maturityDate,
                    firstCouponDate,
                    floatingSpreadBps,
                    referenceIndexRate,
                    creditSpreadBps,
                    stepUpRules,
                    amortizationRules
            );
        }
    }

    public record SinglePriceRequest(
            @NotNull @Valid BondTermSheetDto bond,
            @NotNull @Valid YieldCurveDto yieldCurve,
            @NotNull LocalDate settlementDate,
            Set<LocalDate> holidays
    ) {
    }

    public record BatchPriceRequest(
            @NotEmpty @Valid List<BondTermSheetDto> bonds,
            @NotNull @Valid YieldCurveDto yieldCurve,
            @NotNull LocalDate settlementDate,
            Set<LocalDate> holidays
    ) {
    }

    public record ElasticityRequest(
            @NotBlank String isin,
            @NotEmpty @Valid List<DemandPoint> demandCurve,
            @NotNull @DecimalMin("0.0001") BigDecimal baseCleanPrice,
            @NotNull BigDecimal priceShock,
            @NotNull BigDecimal yieldShockBps,
            com.yubi.pricing.engine.pricing.DemandElasticityEngine.ExtrapolationPolicy extrapolationPolicy
    ) {
    }
}
