package com.banking.poc5.reactive.service;

import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Service;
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

    public ReactiveFraudScoringService(ReactiveStringRedisTemplate reactiveRedis) {
        this.reactiveRedis = reactiveRedis;
    }

    /**
     * Non-blocking reactive evaluation combining parallel Mono.zip rule pipelines
     * and optional reactive Redis risk-counter lookup with graceful fallback.
     */
    public Mono<FraudAlertEvent> evaluateTransaction(FraudEvaluationRequest request) {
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

        return Mono.zip(amountRisk, geoRisk, redisVelocityRisk)
                .map(tuple -> {
                    int score = Math.min(100, tuple.getT1() + tuple.getT2() + tuple.getT3());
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
