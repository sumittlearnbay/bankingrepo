package com.banking.platform.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class BankingGatewayTest {

    @Autowired
    private BankingGatewayApplication.GatewayFallbackController fallbackController;

    @Autowired
    private Environment env;

    @Test
    void fallbackControllerReturnsServiceUnavailablePayload() {
        var response = fallbackController.fallback("poc2").block();
        assertThat(response).isNotNull();
        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).containsEntry("service", "poc2");
        assertThat(response.getBody()).containsEntry("status", "CIRCUIT_BREAKER_OPEN_FALLBACK");
        assertThat(env.getProperty("resilience4j.circuitbreaker.configs.default.failureRateThreshold")).isEqualTo("50");
    }
}
