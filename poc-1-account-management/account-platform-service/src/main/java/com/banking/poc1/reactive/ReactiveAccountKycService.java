package com.banking.poc1.reactive;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.platform.search.ElasticBankingDocument;
import com.banking.poc1.domain.AccountDomain.BankAccountEntity;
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
public class ReactiveAccountKycService {

    public static final String INDEX_NAME = "poc1-accounts";
    public static final String CB_NAME = "poc1-kyc-webclient";

    public record KycExternalCheck(String email, String decision, String provider) {}
    public record AccountStreamEvent(String accountId, String status, String timestamp) {}

    private final WebClient webClient;
    private final AccountFluxRepository accountFluxRepo;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final BankingElasticSearchService elasticSearchService;
    private final Sinks.Many<AccountStreamEvent> eventSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveAccountKycService(
            WebClient.Builder builder,
            AccountFluxRepository accountFluxRepo,
            BankingCircuitBreakerService circuitBreakerService,
            BankingElasticSearchService elasticSearchService,
            @Value("${banking.poc1.kyc-url:http://localhost:8083}") String kycUrl) {
        this.webClient = builder.baseUrl(kycUrl).build();
        this.accountFluxRepo = accountFluxRepo;
        this.circuitBreakerService = circuitBreakerService;
        this.elasticSearchService = elasticSearchService;
    }

    public Mono<KycExternalCheck> verifyKycWithWebClient(String email, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        Mono<KycExternalCheck> upstream = client.post()
                .uri("/api/v1/integration/reactive/dispatch")
                .bodyValue(Map.of("partnerCode", "KYC_BUREAU", "format", "JSON", "payload", email))
                .retrieve()
                .bodyToMono(KycExternalCheck.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)));

        return circuitBreakerService.executeProtected(CB_NAME, upstream, ex -> Mono.just(new KycExternalCheck(
                email,
                email != null && email.contains("sanctioned") ? "REJECTED" : "VERIFIED_FALLBACK",
                "CIRCUIT_BREAKER_FALLBACK"
        )));
    }

    public Mono<ElasticBankingDocument> indexAccountToElastic(String accountId, String customerId, String status, ExchangeFunction customExchange) {
        var doc = new ElasticBankingDocument(
                accountId, "POC1", "BANK_ACCOUNT",
                "Account " + accountId + " (" + customerId + ")",
                "Digital banking onboarding account status=" + status,
                status, Instant.now(), Map.of("customerId", customerId));
        return elasticSearchService.indexDocument(INDEX_NAME, doc, customExchange);
    }

    public Mono<SearchResponse> searchAccounts(String query, ExchangeFunction customExchange) {
        return elasticSearchService.search(INDEX_NAME, query, customExchange);
    }

    public CircuitBreakerSnapshot circuitBreakerStatus() {
        return circuitBreakerService.snapshot(CB_NAME);
    }

    public Mono<ReactivePipelineResult> executeReactiveAccountPipeline(String accountId, ExchangeFunction customExchange) {
        Mono<BankAccountEntity> ensured = accountFluxRepo.findByIdMono(accountId)
                .switchIfEmpty(Mono.defer(() -> accountFluxRepo.saveMono(
                        new BankAccountEntity(accountId, "CUST-" + accountId, "USD", new BigDecimal("500.00"))
                )));

        return ensured.flatMap(saved -> indexAccountToElastic(saved.getAccountId(), saved.getCustomerId(), saved.getStatus().name(), customExchange)
                .then(ReactiveOperatorsSupport.executeAllOperatorsDemo(
                        "POC1-ACCOUNT",
                        accountFluxRepo.findAllFlux().map(BankAccountEntity::getAccountId),
                        accountFluxRepo.countMono(),
                        Mono.just(saved.getAccountId()),
                        Mono.fromCallable(() -> saved.getCurrency() + ":" + saved.getStatus()),
                        verifyKycWithWebClient("kyc+" + saved.getAccountId() + "@bank.local", customExchange)
                                .map(KycExternalCheck::decision)
                )));
    }

    public void emitAccountEvent(String accountId, String status) {
        eventSink.tryEmitNext(new AccountStreamEvent(accountId, status, Instant.now().toString()));
    }

    public Flux<AccountStreamEvent> streamAccountEvents() {
        return eventSink.asFlux();
    }

    public void subscribeAccountEvents(Subscriber<? super AccountStreamEvent> subscriber) {
        Publisher<AccountStreamEvent> publisher = eventSink.asFlux();
        publisher.subscribe(subscriber);
    }
}
