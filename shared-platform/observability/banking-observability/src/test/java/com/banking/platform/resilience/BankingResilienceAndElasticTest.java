package com.banking.platform.resilience;

import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.ElasticBankingDocument;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BankingResilienceAndElasticTest {

    @Test
    void verifiesCircuitBreakerTransitionsClosedToOpenAndElasticsearchIndexSearchFallback() {
        CircuitBreakerConfig cfg = CircuitBreakerConfig.custom()
                .slidingWindowSize(3)
                .minimumNumberOfCalls(3)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .build();
        var cbService = new BankingCircuitBreakerService(CircuitBreakerRegistry.of(cfg));
        var esService = new BankingElasticSearchService(WebClient.builder(), cbService, "http://localhost:9200");

        // 1. Live Elasticsearch REST stub: PUT /_doc/{id} and POST /_search returning hits
        ExchangeFunction esOk = req -> {
            if (req.url().getPath().endsWith("/_search")) {
                return Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("""
                                {"hits":{"hits":[{"_source":{"id":"DOC-1","poc":"POC1","entityType":"ACCOUNT","title":"Alice USD","content":"ACTIVE","status":"ACTIVE"}}]}}
                                """)
                        .build());
            }
            return Mono.just(ClientResponse.create(HttpStatus.CREATED)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"_id\":\"DOC-1\",\"result\":\"created\"}")
                    .build());
        };

        var doc = new ElasticBankingDocument("DOC-1", "POC1", "ACCOUNT", "Alice USD", "ACTIVE", "ACTIVE", Instant.now(), Map.of());
        StepVerifier.create(esService.indexDocument("poc1-accounts", doc, esOk))
                .assertNext(saved -> assertEquals("DOC-1", saved.id()))
                .verifyComplete();

        StepVerifier.create(esService.search("poc1-accounts", "Alice", esOk))
                .assertNext(resp -> {
                    assertEquals("ELASTICSEARCH", resp.source());
                    assertEquals("CLOSED", resp.circuitState());
                    assertEquals(1, resp.totalHits());
                    assertEquals("Alice USD", resp.hits().getFirst().title());
                })
                .verifyComplete();

        // 2. Trip CircuitBreaker after 3 failures -> OPEN state + local mirror fallback
        ExchangeFunction esDown = req -> Mono.error(new RuntimeException("Elasticsearch 503"));
        for (int i = 0; i < 3; i++) {
            StepVerifier.create(esService.search("poc1-accounts", "Alice", esDown))
                    .assertNext(resp -> assertEquals("ELASTICSEARCH_CB_FALLBACK", resp.source()))
                    .verifyComplete();
        }
        assertEquals("OPEN", cbService.snapshot("elasticsearch-poc1-accounts").state());

        // 3. Subsequent call while OPEN is short-circuited without calling ExchangeFunction
        StepVerifier.create(esService.search("poc1-accounts", "Alice", esOk))
                .assertNext(resp -> {
                    assertEquals("ELASTICSEARCH_CB_FALLBACK", resp.source());
                    assertEquals("OPEN", resp.circuitState());
                    assertEquals(1, resp.totalHits());
                    assertTrue(cbService.snapshot("elasticsearch-poc1-accounts").notPermittedCalls() >= 1);
                })
                .verifyComplete();
    }
}
