package com.yubi.pricing.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class BondPricingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthEndpointUpAndMetricsNotExposedPublicly() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isNotFound());
    }

    @Test
    void workbenchFrontendServedAtRootAndHasNoUnsafeInnerHtml() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());

        String appJs = Files.readString(Path.of("src/main/resources/static/app.js"));
        assertThat(appJs).doesNotContain(".innerHTML");
    }

    @Test
    void priceSingleBondReturnsDeterministicAnalytics() throws Exception {
        String payload = """
                {
                  "bond": {
                    "isin": "INE001API001",
                    "faceValue": 1000.0,
                    "annualCouponRate": 0.08,
                    "couponType": "FIXED",
                    "frequency": "SEMI_ANNUAL",
                    "dayCount": "ACT_ACT_ISDA",
                    "businessDayConvention": "MODIFIED_FOLLOWING",
                    "issueDate": "2024-01-15",
                    "maturityDate": "2029-01-15",
                    "creditSpreadBps": 100.0
                  },
                  "yieldCurve": {
                    "valuationDate": "2026-06-15",
                    "points": [
                      {"tenorYears": 1.0, "zeroRate": 0.065},
                      {"tenorYears": 5.0, "zeroRate": 0.072}
                    ]
                  },
                  "settlementDate": "2026-06-15"
                }
                """;

        mockMvc.perform(post("/api/v1/bonds/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isin").value("INE001API001"))
                .andExpect(jsonPath("$.dirtyPrice").isNumber())
                .andExpect(jsonPath("$.cleanPrice").isNumber())
                .andExpect(jsonPath("$.yieldToMaturity").isNumber())
                .andExpect(jsonPath("$.ytmStatus").value("CONVERGED_NEWTON"))
                .andExpect(jsonPath("$.dv01").isNumber());
    }

    @Test
    void batchAndElasticityEndpointsWork() throws Exception {
        String batchPayload = """
                {
                  "settlementDate": "2026-06-15",
                  "yieldCurve": {
                    "valuationDate": "2026-06-15",
                    "points": [{"tenorYears": 1.0, "zeroRate": 0.065}, {"tenorYears": 5.0, "zeroRate": 0.072}]
                  },
                  "bonds": [
                    {
                      "isin": "<img src=x onerror=alert(1)>",
                      "faceValue": 1000.0,
                      "annualCouponRate": 0.08,
                      "couponType": "FIXED",
                      "frequency": "SEMI_ANNUAL",
                      "dayCount": "ACT_365F",
                      "businessDayConvention": "MODIFIED_FOLLOWING",
                      "issueDate": "2024-01-15",
                      "maturityDate": "2029-01-15"
                    }
                  ]
                }
                """;

        mockMvc.perform(post("/api/v1/bonds/batch")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(batchPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.metrics.totalBonds").value(1))
                .andExpect(jsonPath("$.results[0].dirtyPrice").isNumber());

        String elasticityPayload = """
                {
                  "isin": "INE001API001",
                  "demandCurve": [
                    {"cleanPrice": 960.0, "quantity": 18000},
                    {"cleanPrice": 1040.0, "quantity": 7200}
                  ],
                  "baseCleanPrice": 995.0,
                  "priceShock": -5.0,
                  "yieldShockBps": 12.5
                }
                """;

        mockMvc.perform(post("/api/v1/bonds/elasticity")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(elasticityPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.elasticityRegime").value("ELASTIC"))
                .andExpect(jsonPath("$.extrapolated").value(false));
    }

    @Test
    void invalidTermSheetReturnsProblemDetail400() throws Exception {
        String invalidPayload = """
                {
                  "bond": {
                    "isin": "",
                    "faceValue": -100,
                    "annualCouponRate": 0.08,
                    "couponType": "FIXED",
                    "frequency": "SEMI_ANNUAL",
                    "dayCount": "ACT_ACT_ISDA",
                    "businessDayConvention": "MODIFIED_FOLLOWING",
                    "issueDate": "2024-01-15",
                    "maturityDate": "2029-01-15"
                  },
                  "yieldCurve": {
                    "valuationDate": "2026-06-15",
                    "points": [{"tenorYears": 1.0, "zeroRate": 0.065}]
                  },
                  "settlementDate": "2026-06-15"
                }
                """;

        mockMvc.perform(post("/api/v1/bonds/price")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidPayload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Request Validation Failed"));
    }
}
