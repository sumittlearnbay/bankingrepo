package com.banking.platform.resilience;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.reactor.circuitbreaker.operator.CircuitBreakerOperator;
import reactor.core.publisher.Mono;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Shared Resilience4j Circuit Breaker facade for all 6 POC microservices.
 * Protects WebClient calls, Elasticsearch queries, and cross-service RPCs
 * with CLOSED -> OPEN -> HALF_OPEN state transitions and fast fallbacks.
 */
public class BankingCircuitBreakerService {

    public record CircuitBreakerSnapshot(
            String name,
            String state,
            float failureRate,
            int bufferedCalls,
            int failedCalls,
            long notPermittedCalls
    ) {}

    private final CircuitBreakerRegistry registry;

    public BankingCircuitBreakerService(CircuitBreakerRegistry registry) {
        this.registry = registry;
    }

    public CircuitBreaker circuitBreaker(String name) {
        return registry.circuitBreaker(name);
    }

    public <T> Mono<T> executeProtected(
            String circuitName,
            Mono<T> upstream,
            Function<Throwable, Mono<T>> fallback) {
        CircuitBreaker cb = circuitBreaker(circuitName);
        return upstream
                .transformDeferred(CircuitBreakerOperator.of(cb))
                .onErrorResume(fallback);
    }

    public <T> T executeBlocking(
            String circuitName,
            Supplier<T> upstream,
            Function<Throwable, T> fallback) {
        CircuitBreaker cb = circuitBreaker(circuitName);
        try {
            return cb.executeSupplier(upstream);
        } catch (Throwable ex) {
            return fallback.apply(ex);
        }
    }

    public CircuitBreakerSnapshot snapshot(String circuitName) {
        CircuitBreaker cb = circuitBreaker(circuitName);
        CircuitBreaker.Metrics metrics = cb.getMetrics();
        return new CircuitBreakerSnapshot(
                circuitName,
                cb.getState().name(),
                metrics.getFailureRate(),
                metrics.getNumberOfBufferedCalls(),
                metrics.getNumberOfFailedCalls(),
                metrics.getNumberOfNotPermittedCalls()
        );
    }

    public void reset(String circuitName) {
        circuitBreaker(circuitName).reset();
    }
}
