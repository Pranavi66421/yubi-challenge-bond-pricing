package com.yubi.pricing.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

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
    void healthEndpointUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void workbenchFrontendServedAtRoot() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk());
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
                .andExpect(jsonPath("$.dv01").isNumber());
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
