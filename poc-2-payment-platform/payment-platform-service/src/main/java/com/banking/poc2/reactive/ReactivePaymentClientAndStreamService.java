package com.banking.poc2.reactive;

import org.springframework.beans.factory.annotation.Value;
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
import java.util.Map;

@Service
public class ReactivePaymentClientAndStreamService {

    public record PreCheckQuote(String sender, BigDecimal amount, String status, int riskScore, String source) {}
    public record PaymentStreamEvent(String paymentId, String sender, String receiver, BigDecimal amount, String status, Instant timestamp) {}

    private final WebClient webClient;
    private final Sinks.Many<PaymentStreamEvent> paymentSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactivePaymentClientAndStreamService(
            WebClient.Builder webClientBuilder,
            @Value("${banking.poc2.fx-risk-base-url:http://localhost:8088}") String fxRiskBaseUrl) {
        this.webClient = webClientBuilder.baseUrl(fxRiskBaseUrl).build();
    }

    /**
     * Non-blocking WebClient pre-check with timeout, retry, and graceful reactive fallback.
     */
    public Mono<PreCheckQuote> evaluatePreCheckWithWebClient(String sender, BigDecimal amount, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        return client.post()
                .uri("/api/v1/fraud/reactive/evaluate")
                .bodyValue(Map.of("accountId", sender, "amount", amount, "countryCode", "US"))
                .retrieve()
                .bodyToMono(PreCheckQuote.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)))
                .onErrorReturn(new PreCheckQuote(
                        sender,
                        amount,
                        amount.compareTo(new BigDecimal("10000")) >= 0 ? "REVIEW_FALLBACK" : "ALLOW_FALLBACK",
                        amount.compareTo(new BigDecimal("10000")) >= 0 ? 70 : 15,
                        "WEBCLIENT_FALLBACK"
                ));
    }

    public void emitPaymentEvent(PaymentStreamEvent event) {
        paymentSink.tryEmitNext(event);
    }

    public Flux<PaymentStreamEvent> streamPayments() {
        return paymentSink.asFlux();
    }
}
