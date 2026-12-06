package com.yubi.pricing.api;

import com.yubi.pricing.api.dto.PricingDtos.BatchPriceRequest;
import com.yubi.pricing.api.dto.PricingDtos.BondTermSheetDto;
import com.yubi.pricing.api.dto.PricingDtos.ElasticityRequest;
import com.yubi.pricing.api.dto.PricingDtos.SinglePriceRequest;
import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.model.ElasticityResult;
import com.yubi.pricing.engine.model.PricingResult;
import com.yubi.pricing.engine.pricing.BatchPricingService;
import com.yubi.pricing.engine.pricing.BondPricingEngine;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/bonds")
public class BondPricingController {

    private final BondPricingEngine pricingEngine;
    private final BatchPricingService batchPricingService;
    private final DemandElasticityEngine elasticityEngine;
    private final HolidayCalendar defaultCalendar;

    public BondPricingController(
            BondPricingEngine pricingEngine,
            BatchPricingService batchPricingService,
            DemandElasticityEngine elasticityEngine,
            HolidayCalendar defaultCalendar
    ) {
        this.pricingEngine = pricingEngine;
        this.batchPricingService = batchPricingService;
        this.elasticityEngine = elasticityEngine;
        this.defaultCalendar = defaultCalendar;
    }

    @PostMapping("/price")
    public ResponseEntity<PricingResult> priceSingle(@Valid @RequestBody SinglePriceRequest request) {
        HolidayCalendar calendar = resolveCalendar(request.holidays());
        PricingResult result = pricingEngine.price(
                request.bond().toDomain(),
                request.yieldCurve().toDomain(),
                request.settlementDate(),
                calendar
        );
        return ResponseEntity.ok(result);
    }

    @PostMapping("/batch")
    public ResponseEntity<BatchPricingService.BatchPricingOutcome> priceBatch(
            @Valid @RequestBody BatchPriceRequest request
    ) {
        HolidayCalendar calendar = resolveCalendar(request.holidays());
        var bonds = request.bonds().stream().map(BondTermSheetDto::toDomain).toList();
        var outcome = batchPricingService.priceBatch(
                bonds,
                request.yieldCurve().toDomain(),
                request.settlementDate(),
                calendar
        );
        return ResponseEntity.ok(outcome);
    }

    @PostMapping("/elasticity")
    public ResponseEntity<ElasticityResult> evaluateElasticity(@Valid @RequestBody ElasticityRequest request) {
        var policy = request.extrapolationPolicy() != null
                ? request.extrapolationPolicy()
                : DemandElasticityEngine.ExtrapolationPolicy.REJECT_OUT_OF_RANGE;
        ElasticityResult result = elasticityEngine.evaluate(
                request.isin(),
                request.demandCurve(),
                request.baseCleanPrice(),
                request.priceShock(),
                request.yieldShockBps(),
                policy
        );
        return ResponseEntity.ok(result);
    }

    private HolidayCalendar resolveCalendar(Set<LocalDate> holidays) {
        if (holidays == null || holidays.isEmpty()) {
            return defaultCalendar;
        }
        return HolidayCalendar.of("CUSTOM", holidays);
    }
}
