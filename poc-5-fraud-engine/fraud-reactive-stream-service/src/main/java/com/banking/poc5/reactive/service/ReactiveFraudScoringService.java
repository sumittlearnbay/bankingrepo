package com.banking.poc5.reactive.service;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.platform.search.ElasticBankingDocument;
import com.banking.poc5.reactive.repo.ReactiveFraudFluxRepository;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@Service
public class ReactiveFraudScoringService {

    public static final String CB_NAME = "poc5-reactive-sanction-cb";
    public static final String INDEX_NAME = "poc5-reactive-alerts";

    public record FraudEvaluationRequest(String accountId, BigDecimal amount, String countryCode) {}
    public record FraudAlertEvent(String alertId, String accountId, int riskScore, String decision, Instant timestamp) {}
    public record ReactiveFraudPipelineReport(
            String zipSummary,
            List<String> concatStages,
            List<String> mergeStages,
            List<String> zippedPairs,
            List<List<String>> bufferedStages,
            int reducedRisk,
            long repoCount,
            List<String> subscribedFromPublisher
    ) {}

    private final Sinks.Many<FraudAlertEvent> alertSink = Sinks.many().multicast().onBackpressureBuffer(256, false);
    private final ReactiveStringRedisTemplate reactiveRedis;
    private final WebClient webClient;
    private final ReactiveFraudFluxRepository fluxRepository;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final BankingElasticSearchService elasticSearchService;

    public ReactiveFraudScoringService(
            ReactiveStringRedisTemplate reactiveRedis,
            WebClient webClient,
            ReactiveFraudFluxRepository fluxRepository,
            BankingCircuitBreakerService circuitBreakerService,
            BankingElasticSearchService elasticSearchService) {
        this.reactiveRedis = reactiveRedis;
        this.webClient = webClient;
        this.fluxRepository = fluxRepository;
        this.circuitBreakerService = circuitBreakerService;
        this.elasticSearchService = elasticSearchService;
    }

    public Mono<FraudAlertEvent> evaluateTransaction(FraudEvaluationRequest request) {
        return evaluateTransaction(request, null);
    }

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

        Mono<Integer> sanctionCall = sanctionClient.get()
                .uri("http://localhost:8086/api/v1/sanctions/{accountId}", request.accountId())
                .retrieve()
                .bodyToMono(String.class)
                .timeout(Duration.ofMillis(100))
                .map(body -> body.contains("WATCHLIST") ? 25 : 0);

        Mono<Integer> sanctionWebClientRisk = circuitBreakerService.executeProtected(CB_NAME, sanctionCall, ex -> Mono.just(0));

        return Mono.zip(amountRisk, geoRisk, redisVelocityRisk, sanctionWebClientRisk)
                .flatMap(tuple -> {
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
                    var doc = new ElasticBankingDocument(
                            event.alertId(), "POC5-REACTIVE", "FRAUD_ALERT",
                            "Alert " + event.alertId() + " (" + event.accountId() + ")",
                            "Netty WebFlux score=" + score + " decision=" + decision,
                            decision, event.timestamp(), Map.of("riskScore", score));
                    return elasticSearchService.indexDocument(INDEX_NAME, doc, null)
                            .then(fluxRepository.saveMono(event));
                });
    }

    public Mono<SearchResponse> searchAlerts(String query) {
        return elasticSearchService.search(INDEX_NAME, query, null);
    }

    public CircuitBreakerSnapshot circuitBreakerStatus() {
        return circuitBreakerService.snapshot(CB_NAME);
    }

    public Mono<ReactiveFraudPipelineReport> executeReactiveOperatorsPipeline(String accountId) {
        Mono<String> primary = Mono.defer(() -> Mono.just(accountId)).filter(s -> !s.isBlank()).switchIfEmpty(Mono.just("ACC-DEF"));
        Mono<String> secondary = Mono.<String>empty().defaultIfEmpty("NETTY-WEBFLUX");
        Mono<String> zipMono = Mono.when(primary, secondary)
                .then(Mono.zip(primary, secondary).map(t -> t.getT1() + "@" + t.getT2()));

        Flux<String> concatFlux = Flux.concat(
                Flux.just("INGEST", "VELOCITY"),
                fluxRepository.findAllFlux().map(FraudAlertEvent::accountId).take(3)
        ).distinct();

        Flux<String> mergeFlux = Flux.merge(Mono.just("GEO"), Mono.just("SANCTIONS"));
        Flux<String> zippedFlux = Flux.zip(Flux.range(1, 2), Flux.just("RULE_1", "RULE_2"), (i, r) -> i + ":" + r);

        return Mono.zip(zipMono, fluxRepository.countMono(), concatFlux.collectList(), mergeFlux.collectList(), zippedFlux.collectList())
                .flatMap(t5 -> primary.flatMapMany(id -> Flux.just(id + "-1", id + "-2", id + "-3", id + "-4"))
                        .concatMap(Mono::just)
                        .buffer(2)
                        .collectList()
                        .zipWith(Flux.just(10, 20, 30).reduce(0, Integer::sum))
                        .map(pair -> {
                            Publisher<String> pub = Flux.fromIterable(t5.getT3());
                            List<String> received = Collections.synchronizedList(new ArrayList<>());
                            CountDownLatch latch = new CountDownLatch(1);
                            pub.subscribe(new Subscriber<>() {
                                Subscription sub;
                                @Override public void onSubscribe(Subscription s) { this.sub = s; s.request(2); }
                                @Override public void onNext(String item) { received.add(item); sub.request(1); }
                                @Override public void onError(Throwable t) { latch.countDown(); }
                                @Override public void onComplete() { latch.countDown(); }
                            });
                            try { latch.await(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                            return new ReactiveFraudPipelineReport(
                                    t5.getT1(), t5.getT3(), t5.getT4(), t5.getT5(),
                                    pair.getT1(), pair.getT2(), t5.getT2(), List.copyOf(received)
                            );
                        }));
    }

    public Flux<FraudAlertEvent> streamAlerts() {
        return alertSink.asFlux();
    }

    public void subscribeAlerts(Subscriber<? super FraudAlertEvent> subscriber) {
        Publisher<FraudAlertEvent> publisher = alertSink.asFlux();
        publisher.subscribe(subscriber);
    }

    public int subscriberCount() {
        return alertSink.currentSubscriberCount();
    }
}
