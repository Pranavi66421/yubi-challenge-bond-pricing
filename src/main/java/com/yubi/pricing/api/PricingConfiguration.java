package com.yubi.pricing.api;

import com.yubi.pricing.engine.calendar.HolidayCalendar;
import com.yubi.pricing.engine.pricing.BatchPricingService;
import com.yubi.pricing.engine.pricing.BondPricingEngine;
import com.yubi.pricing.engine.pricing.DemandElasticityEngine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PricingConfiguration {

    @Bean
    public BondPricingEngine bondPricingEngine(
            @Value("${yubi.pricing.solver.max-newton-iterations:60}") int maxNewton,
            @Value("${yubi.pricing.solver.max-bisection-iterations:140}") int maxBisection
    ) {
        return new BondPricingEngine(maxNewton, maxBisection);
    }

    @Bean
    public DemandElasticityEngine demandElasticityEngine() {
        return new DemandElasticityEngine();
    }

    @Bean
    public BatchPricingService batchPricingService(
            BondPricingEngine engine,
            @Value("${yubi.pricing.batch.max-size:10000}") int maxBatchSize,
            @Value("${yubi.pricing.batch.max-concurrency:32}") int maxConcurrency
    ) {
        return new BatchPricingService(engine, maxBatchSize, maxConcurrency);
    }

    @Bean
    public HolidayCalendar defaultHolidayCalendar() {
        return HolidayCalendar.weekendsOnly();
    }
}
