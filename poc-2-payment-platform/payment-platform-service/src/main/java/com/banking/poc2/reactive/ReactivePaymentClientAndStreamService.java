package com.banking.poc2.reactive;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.platform.search.ElasticBankingDocument;
import com.banking.poc2.domain.PaymentDomain.PaymentOrder;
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
public class ReactivePaymentClientAndStreamService {

    public static final String INDEX_NAME = "poc2-payments";
    public static final String CB_NAME = "poc2-fraud-precheck-cb";

    public record PreCheckQuote(String sender, BigDecimal amount, String status, int riskScore, String source) {}
    public record PaymentStreamEvent(String paymentId, String sender, String receiver, BigDecimal amount, String status, Instant timestamp) {}

    private final WebClient webClient;
    private final PaymentFluxRepository paymentFluxRepo;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final BankingElasticSearchService elasticSearchService;
    private final Sinks.Many<PaymentStreamEvent> paymentSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactivePaymentClientAndStreamService(
            WebClient.Builder webClientBuilder,
            PaymentFluxRepository paymentFluxRepo,
            BankingCircuitBreakerService circuitBreakerService,
            BankingElasticSearchService elasticSearchService,
            @Value("${banking.poc2.fx-risk-base-url:http://localhost:8088}") String fxRiskBaseUrl) {
        this.webClient = webClientBuilder.baseUrl(fxRiskBaseUrl).build();
        this.paymentFluxRepo = paymentFluxRepo;
        this.circuitBreakerService = circuitBreakerService;
        this.elasticSearchService = elasticSearchService;
    }

    public Mono<PreCheckQuote> evaluatePreCheckWithWebClient(String sender, BigDecimal amount, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        Mono<PreCheckQuote> upstream = client.post()
                .uri("/api/v1/fraud/reactive/evaluate")
                .bodyValue(Map.of("accountId", sender, "amount", amount, "countryCode", "US"))
                .retrieve()
                .bodyToMono(PreCheckQuote.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)));

        return circuitBreakerService.executeProtected(CB_NAME, upstream, ex -> Mono.just(new PreCheckQuote(
                sender,
                amount,
                amount.compareTo(new BigDecimal("10000")) >= 0 ? "REVIEW_FALLBACK" : "ALLOW_FALLBACK",
                amount.compareTo(new BigDecimal("10000")) >= 0 ? 70 : 15,
                "WEBCLIENT_FALLBACK"
        )));
    }

    public Mono<ElasticBankingDocument> indexPaymentToElastic(String paymentId, String sender, String status, ExchangeFunction customExchange) {
        var doc = new ElasticBankingDocument(
                paymentId, "POC2", "PAYMENT_ORDER",
                "Payment " + paymentId + " from " + sender,
                "Real-time ledger payment transfer status=" + status,
                status, Instant.now(), Map.of("sender", sender));
        return elasticSearchService.indexDocument(INDEX_NAME, doc, customExchange);
    }

    public Mono<SearchResponse> searchPayments(String query, ExchangeFunction customExchange) {
        return elasticSearchService.search(INDEX_NAME, query, customExchange);
    }

    public CircuitBreakerSnapshot circuitBreakerStatus() {
        return circuitBreakerService.snapshot(CB_NAME);
    }

    public Mono<ReactivePipelineResult> executeReactivePaymentPipeline(String paymentId, ExchangeFunction customExchange) {
        Mono<PaymentOrder> ensured = paymentFluxRepo.findByIdMono(paymentId)
                .switchIfEmpty(Mono.defer(() -> paymentFluxRepo.saveMono(
                        new PaymentOrder(paymentId, "W-RX-A", "W-RX-B", new BigDecimal("250.00"))
                )));

        return ensured.flatMap(saved -> indexPaymentToElastic(saved.getPaymentId(), "W-RX-A", saved.getStatus().name(), customExchange)
                .then(ReactiveOperatorsSupport.executeAllOperatorsDemo(
                        "POC2-PAYMENT",
                        paymentFluxRepo.findAllFlux().map(PaymentOrder::getPaymentId),
                        paymentFluxRepo.countMono(),
                        Mono.just(saved.getPaymentId()),
                        Mono.fromCallable(() -> saved.getStatus().name()),
                        evaluatePreCheckWithWebClient("W-RX-A", new BigDecimal("250.00"), customExchange)
                                .map(PreCheckQuote::status)
                )));
    }

    public void emitPaymentEvent(PaymentStreamEvent event) {
        paymentSink.tryEmitNext(event);
    }

    public Flux<PaymentStreamEvent> streamPayments() {
        return paymentSink.asFlux();
    }

    public void subscribePaymentEvents(Subscriber<? super PaymentStreamEvent> subscriber) {
        Publisher<PaymentStreamEvent> publisher = paymentSink.asFlux();
        publisher.subscribe(subscriber);
    }
}
