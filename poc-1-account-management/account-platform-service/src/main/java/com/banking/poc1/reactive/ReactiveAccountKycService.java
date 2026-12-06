package com.banking.poc1.reactive;

import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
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

    public record KycExternalCheck(String email, String decision, String provider) {}
    public record AccountStreamEvent(String accountId, String status, String timestamp) {}

    private final WebClient webClient;
    private final AccountFluxRepository accountFluxRepo;
    private final Sinks.Many<AccountStreamEvent> eventSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveAccountKycService(
            WebClient.Builder builder,
            AccountFluxRepository accountFluxRepo,
            @Value("${banking.poc1.kyc-url:http://localhost:8083}") String kycUrl) {
        this.webClient = builder.baseUrl(kycUrl).build();
        this.accountFluxRepo = accountFluxRepo;
    }

    public Mono<KycExternalCheck> verifyKycWithWebClient(String email, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        return client.post()
                .uri("/api/v1/integration/reactive/dispatch")
                .bodyValue(Map.of("partnerCode", "KYC_BUREAU", "format", "JSON", "payload", email))
                .retrieve()
                .bodyToMono(KycExternalCheck.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)))
                .onErrorReturn(new KycExternalCheck(
                        email,
                        email != null && email.contains("sanctioned") ? "REJECTED" : "VERIFIED_FALLBACK",
                        "WEBCLIENT_FALLBACK"
                ));
    }

    public Mono<ReactivePipelineResult> executeReactiveAccountPipeline(String accountId, ExchangeFunction customExchange) {
        Mono<BankAccountEntity> ensured = accountFluxRepo.findByIdMono(accountId)
                .switchIfEmpty(Mono.defer(() -> accountFluxRepo.saveMono(
                        new BankAccountEntity(accountId, "CUST-" + accountId, "USD", new BigDecimal("500.00"))
                )));

        return ensured.flatMap(saved -> ReactiveOperatorsSupport.executeAllOperatorsDemo(
                "POC1-ACCOUNT",
                accountFluxRepo.findAllFlux().map(BankAccountEntity::getAccountId),
                accountFluxRepo.countMono(),
                Mono.just(saved.getAccountId()),
                Mono.fromCallable(() -> saved.getCurrency() + ":" + saved.getStatus()),
                verifyKycWithWebClient("kyc+" + saved.getAccountId() + "@bank.local", customExchange)
                        .map(KycExternalCheck::decision)
        ));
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
