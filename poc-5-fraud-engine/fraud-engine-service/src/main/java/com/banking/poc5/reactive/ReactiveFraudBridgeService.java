package com.banking.poc5.reactive;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.platform.search.ElasticBankingDocument;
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

    public static final String INDEX_NAME = "poc5-fraud-cases";
    public static final String CB_NAME = "poc5-fraud-reactive-cb";

    public record ReactiveRiskScore(String accountId, int riskScore, String decision) {}
    public record FraudStreamEvent(String sagaId, String accountId, int riskScore, String status, String timestamp) {}

    private final WebClient webClient;
    private final FraudFluxRepository fraudFluxRepo;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final BankingElasticSearchService elasticSearchService;
    private final Sinks.Many<FraudStreamEvent> fraudSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveFraudBridgeService(
            WebClient.Builder builder,
            FraudFluxRepository fraudFluxRepo,
            BankingCircuitBreakerService circuitBreakerService,
            BankingElasticSearchService elasticSearchService,
            @Value("${banking.poc5.reactive-url:http://localhost:8088}") String reactiveUrl) {
        this.webClient = builder.baseUrl(reactiveUrl).build();
        this.fraudFluxRepo = fraudFluxRepo;
        this.circuitBreakerService = circuitBreakerService;
        this.elasticSearchService = elasticSearchService;
    }

    public Mono<ReactiveRiskScore> scoreWithReactiveEngineWebClient(
            String accountId, BigDecimal amount, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        Mono<ReactiveRiskScore> upstream = client.post()
                .uri("/api/v1/fraud/reactive/evaluate")
                .bodyValue(Map.of("accountId", accountId, "amount", amount, "countryCode", "US"))
                .retrieve()
                .bodyToMono(ReactiveRiskScore.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)));

        return circuitBreakerService.executeProtected(CB_NAME, upstream, ex -> Mono.just(new ReactiveRiskScore(
                accountId,
                amount.compareTo(new BigDecimal("10000")) >= 0 ? 85 : 20,
                amount.compareTo(new BigDecimal("10000")) >= 0 ? "HOLD_HIGH_RISK" : "ALLOW"
        )));
    }

    public Mono<ElasticBankingDocument> indexFraudCaseToElastic(String caseId, String accountId, int score, String decision, ExchangeFunction customExchange) {
        var doc = new ElasticBankingDocument(
                caseId, "POC5", "FRAUD_CASE",
                "Fraud case " + caseId + " account=" + accountId,
                "Kafka Streams + WebFlux riskScore=" + score + " decision=" + decision,
                decision, Instant.now(), Map.of("accountId", accountId, "riskScore", score));
        return elasticSearchService.indexDocument(INDEX_NAME, doc, customExchange);
    }

    public Mono<SearchResponse> searchFraudCases(String query, ExchangeFunction customExchange) {
        return elasticSearchService.search(INDEX_NAME, query, customExchange);
    }

    public CircuitBreakerSnapshot circuitBreakerStatus() {
        return circuitBreakerService.snapshot(CB_NAME);
    }

    public Mono<ReactivePipelineResult> executeReactiveFraudPipeline(String caseId, ExchangeFunction customExchange) {
        Mono<FraudCaseRecord> ensured = fraudFluxRepo.findByIdMono(caseId)
                .switchIfEmpty(Mono.defer(() -> fraudFluxRepo.saveMono(
                        new FraudCaseRecord(caseId, "ACC-" + caseId, 35, "ALLOW")
                )));

        return ensured.flatMap(saved -> indexFraudCaseToElastic(saved.getCaseId(), saved.getAccountId(), saved.getRiskScore(), saved.getDecision(), customExchange)
                .then(ReactiveOperatorsSupport.executeAllOperatorsDemo(
                        "POC5-FRAUD",
                        fraudFluxRepo.findAllFlux().map(FraudCaseRecord::getCaseId),
                        fraudFluxRepo.countMono(),
                        Mono.just(saved.getCaseId()),
                        Mono.fromCallable(() -> saved.getAccountId() + ":" + saved.getDecision()),
                        scoreWithReactiveEngineWebClient(saved.getAccountId(), new BigDecimal("500.00"), customExchange)
                                .map(ReactiveRiskScore::decision)
                )));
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
