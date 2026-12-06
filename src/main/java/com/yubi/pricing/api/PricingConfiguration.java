package com.yubi.pricing.api;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.pricing.BatchPricingService;
import com.yubi.pricing.engine.pricing.BondPricingEngine;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PricingConfiguration {

    @Bean
    public BondPricingEngine bondPricingEngine() {
        return new BondPricingEngine();
    }

    @Bean
    public DemandElasticityEngine demandElasticityEngine() {
        return new DemandElasticityEngine();
    }

    @Bean
    public BatchPricingService batchPricingService(BondPricingEngine engine) {
        return new BatchPricingService(engine);
    }

    @Bean
    public HolidayCalendar defaultHolidayCalendar() {
        return HolidayCalendar.weekendsOnly();
    }
}
