package com.banking.poc5.reactive;

import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.poc5.domain.FraudDomain.FraudCaseRecord;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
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
public class ReactiveFraudBridgeService {

    public record ReactiveRiskScore(String accountId, int riskScore, String decision) {}
    public record FraudStreamEvent(String sagaId, String accountId, int riskScore, String status, String timestamp) {}

    private final WebClient webClient;
    private final FraudFluxRepository fraudFluxRepo;
    private final Sinks.Many<FraudStreamEvent> fraudSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveFraudBridgeService(
            WebClient.Builder builder,
            FraudFluxRepository fraudFluxRepo,
            @Value("${banking.poc5.reactive-url:http://localhost:8088}") String reactiveUrl) {
        this.webClient = builder.baseUrl(reactiveUrl).build();
        this.fraudFluxRepo = fraudFluxRepo;
    }

    public Mono<ReactiveRiskScore> scoreWithReactiveEngineWebClient(
            String accountId, BigDecimal amount, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        return client.post()
                .uri("/api/v1/fraud/reactive/evaluate")
                .bodyValue(Map.of("accountId", accountId, "amount", amount, "countryCode", "US"))
                .retrieve()
                .bodyToMono(ReactiveRiskScore.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)))
                .onErrorReturn(new ReactiveRiskScore(
                        accountId,
                        amount.compareTo(new BigDecimal("10000")) >= 0 ? 85 : 20,
                        amount.compareTo(new BigDecimal("10000")) >= 0 ? "HOLD_HIGH_RISK" : "ALLOW"
                ));
    }

    public Mono<ReactivePipelineResult> executeReactiveFraudPipeline(String caseId, ExchangeFunction customExchange) {
        Mono<FraudCaseRecord> ensured = fraudFluxRepo.findByIdMono(caseId)
                .switchIfEmpty(Mono.defer(() -> fraudFluxRepo.saveMono(
                        new FraudCaseRecord(caseId, "ACC-" + caseId, 35, "ALLOW")
                )));

        return ensured.flatMap(saved -> ReactiveOperatorsSupport.executeAllOperatorsDemo(
                "POC5-FRAUD",
                fraudFluxRepo.findAllFlux().map(FraudCaseRecord::getCaseId),
                fraudFluxRepo.countMono(),
                Mono.just(saved.getCaseId()),
                Mono.fromCallable(() -> saved.getAccountId() + ":" + saved.getDecision()),
                scoreWithReactiveEngineWebClient(saved.getAccountId(), new BigDecimal("500.00"), customExchange)
                        .map(ReactiveRiskScore::decision)
        ));
    }

    public void emitFraudEvent(String sagaId, String accountId, int riskScore, String status) {
        fraudSink.tryEmitNext(new FraudStreamEvent(sagaId, accountId, riskScore, status, Instant.now().toString()));
    }

    public Flux<FraudStreamEvent> streamFraudEvents() {
        return fraudSink.asFlux();
    }

    public void subscribeFraudEvents(Subscriber<? super FraudStreamEvent> subscriber) {
        Publisher<FraudStreamEvent> publisher = fraudSink.asFlux();
        publisher.subscribe(subscriber);
    }
}
