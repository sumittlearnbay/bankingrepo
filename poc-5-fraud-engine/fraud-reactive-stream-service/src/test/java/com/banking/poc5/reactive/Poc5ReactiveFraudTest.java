package com.banking.poc5.reactive;

import com.banking.poc5.reactive.service.ReactiveFraudScoringService;
import com.banking.poc5.reactive.service.ReactiveFraudScoringService.FraudAlertEvent;
import com.banking.poc5.reactive.service.ReactiveFraudScoringService.FraudEvaluationRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webtestclient.autoconfigure.AutoConfigureWebTestClient;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.reactive.server.SecurityMockServerConfigurers.mockJwt;

@SpringBootTest
@AutoConfigureWebTestClient
class Poc5ReactiveFraudTest {

    @TestConfiguration
    static class MockReactiveJwtConfig {
        @Bean
        ReactiveJwtDecoder reactiveJwtDecoder() {
            return token -> Mono.just(Jwt.withTokenValue(token).header("alg", "RS256").subject("fraud-analyst").build());
        }
    }

    @Autowired private WebTestClient webTestClient;
    @Autowired private ReactiveFraudScoringService scoringService;

    @Test
    void verifiesReactiveScoringStepVerifierAndWebTestClientSecurity() {
        // 1. StepVerifier on Flux stream + Mono.zip scoring
        StepVerifier.create(
                scoringService.evaluateTransaction(new FraudEvaluationRequest("ACC-RX-1", new BigDecimal("15000"), "GB"))
        ).assertNext(evt -> {
            assertEquals("ACC-RX-1", evt.accountId());
            assertEquals("HOLD_HIGH_RISK", evt.decision());
        }).verifyComplete();

        // 2. Functional RouterFunction public health endpoint
        webTestClient.get()
                .uri("/api/v1/fraud/reactive/health-router")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.engine").isEqualTo("WEBFLUX_NETTY");

        // 3. Secured reactive endpoint rejects unauthenticated (401)
        webTestClient.post()
                .uri("/api/v1/fraud/reactive/evaluate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new FraudEvaluationRequest("ACC-RX-2", new BigDecimal("200"), "US"))
                .exchange()
                .expectStatus().isUnauthorized();

        // 4. Secured reactive endpoint succeeds with mockJwt() (200)
        webTestClient.mutateWith(mockJwt())
                .post()
                .uri("/api/v1/fraud/reactive/evaluate")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new FraudEvaluationRequest("ACC-RX-2", new BigDecimal("200"), "US"))
                .exchange()
                .expectStatus().isOk()
                .expectBody(FraudAlertEvent.class)
                .value(evt -> assertEquals("ALLOW", evt.decision()));

        // 5. WebClient watchlist enrichment increases score & triggers HOLD_HIGH_RISK
        ExchangeFunction watchlistHit = req -> Mono.just(ClientResponse.create(HttpStatus.OK).body("WATCHLIST_MATCH").build());
        StepVerifier.create(scoringService.evaluateTransaction(
                new FraudEvaluationRequest("ACC-WATCH", new BigDecimal("500"), "GB"), watchlistHit))
                .assertNext(evt -> assertEquals("HOLD_HIGH_RISK", evt.decision()))
                .verifyComplete();

        StepVerifier.create(scoringService.executeReactiveOperatorsPipeline("ACC-WATCH"))
                .assertNext(rep -> {
                    assertEquals("ACC-WATCH@NETTY-WEBFLUX", rep.zipSummary());
                    assertEquals(60, rep.reducedRisk());
                    assertEquals(rep.concatStages(), rep.subscribedFromPublisher());
                }).verifyComplete();

        StepVerifier.create(scoringService.searchAlerts("ACC-WATCH"))
                .assertNext(sr -> org.junit.jupiter.api.Assertions.assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        org.junit.jupiter.api.Assertions.assertNotNull(scoringService.circuitBreakerStatus().state());
    }
}
