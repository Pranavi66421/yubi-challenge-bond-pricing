package com.yubi.pricing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Arrays;

@SpringBootApplication
public class BondPricingApplication {

    public static void main(String[] args) {
        SpringApplication app = new SpringApplication(BondPricingApplication.class);
        boolean isBenchmark = Arrays.asList(args).contains("--benchmark")
                || "benchmark".equalsIgnoreCase(System.getenv("YUBI_MODE"));
        if (isBenchmark) {
            app.setWebApplicationType(WebApplicationType.NONE);
        }
        app.run(args);
    }
}
