package com.banking.poc5.reactive.service;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.retry.Retry;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

@Service
public class ReactiveFraudScoringService {

    public record FraudEvaluationRequest(String accountId, BigDecimal amount, String countryCode) {}
    public record FraudAlertEvent(String alertId, String accountId, int riskScore, String decision, Instant timestamp) {}

    private final Sinks.Many<FraudAlertEvent> alertSink = Sinks.many().multicast().onBackpressureBuffer(256, false);
    private final ReactiveStringRedisTemplate reactiveRedis;
    private final WebClient webClient;

    public ReactiveFraudScoringService(ReactiveStringRedisTemplate reactiveRedis, WebClient webClient) {
        this.reactiveRedis = reactiveRedis;
        this.webClient = webClient;
    }

    public Mono<FraudAlertEvent> evaluateTransaction(FraudEvaluationRequest request) {
        return evaluateTransaction(request, null);
    }

    /**
     * Non-blocking reactive evaluation combining parallel Mono.zip rule pipelines,
     * reactive Redis risk-counter lookup, and non-blocking WebClient sanction enrichment.
     */
    public Mono<FraudAlertEvent> evaluateTransaction(FraudEvaluationRequest request, ExchangeFunction customExchange) {
        Mono<Integer> amountRisk = Mono.fromSupplier(() ->
                request.amount().compareTo(new BigDecimal("10000")) >= 0 ? 55 : 15);

        Mono<Integer> geoRisk = Mono.fromSupplier(() ->
                !"US".equalsIgnoreCase(request.countryCode()) ? 35 : 5);

        Mono<Integer> redisVelocityRisk = reactiveRedis.opsForValue()
                .get("fraud:velocity:" + request.accountId())
                .timeout(Duration.ofMillis(120))
                .map(val -> Math.min(30, Integer.parseInt(val) * 10))
                .retryWhen(Retry.max(1))
                .onErrorReturn(10)
                .defaultIfEmpty(10);

        WebClient sanctionClient = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        Mono<Integer> sanctionWebClientRisk = sanctionClient.get()
                .uri("http://localhost:8086/api/v1/sanctions/{accountId}", request.accountId())
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofMillis(100))
                .map(body -> body.contains("WATCHLIST") ? 25 : 0)
                .onErrorReturn(0);

        return Mono.zip(amountRisk, geoRisk, redisVelocityRisk, sanctionWebClientRisk)
                .map(tuple -> {
                    int score = Math.min(100, tuple.getT1() + tuple.getT2() + tuple.getT3() + tuple.getT4());
                    String decision = score >= 75 ? "HOLD_HIGH_RISK" : "ALLOW";
                    FraudAlertEvent event = new FraudAlertEvent(
                            "RX-ALT-" + UUID.randomUUID().toString().substring(0, 8),
                            request.accountId(),
                            score,
                            decision,
                            Instant.now()
                    );
                    alertSink.tryEmitNext(event);
                    return event;
                });
    }

    public Flux<FraudAlertEvent> streamAlerts() {
        return alertSink.asFlux();
    }

    public int subscriberCount() {
        return alertSink.currentSubscriberCount();
    }
}
