package com.banking.poc4.reactive;

import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.poc4.domain.SettlementDomain.SettlementRecord;
import com.banking.poc4.domain.SettlementDomain.SettlementState;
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
public class ReactiveSettlementNotifierService {

    public record ClearingHouseAck(String settlementId, String status, String clearingChannel) {}
    public record SettlementStreamEvent(String settlementId, String amount, String status, String timestamp) {}

    private final WebClient webClient;
    private final SettlementFluxRepository settlementFluxRepo;
    private final Sinks.Many<SettlementStreamEvent> settlementSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveSettlementNotifierService(
            WebClient.Builder builder,
            SettlementFluxRepository settlementFluxRepo,
            @Value("${banking.poc4.clearing-url:http://localhost:8083}") String clearingUrl) {
        this.webClient = builder.baseUrl(clearingUrl).build();
        this.settlementFluxRepo = settlementFluxRepo;
    }

    public Mono<ClearingHouseAck> notifyClearingHouseWithWebClient(
            String settlementId, BigDecimal amount, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        return client.post()
                .uri("/api/v1/integration/reactive/dispatch")
                .bodyValue(Map.of("partnerCode", "CLEARING_HOUSE", "format", "ISO20022", "payload", settlementId + ":" + amount))
                .retrieve()
                .bodyToMono(ClearingHouseAck.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)))
                .onErrorReturn(new ClearingHouseAck(settlementId, "QUEUED_RECONCILIATION", "WEBCLIENT_FALLBACK"))
                .doOnNext(ack -> emitSettlementEvent(settlementId, amount.toPlainString(), ack.status()));
    }

    public Mono<ReactivePipelineResult> executeReactiveSettlementPipeline(String settlementId, ExchangeFunction customExchange) {
        Mono<SettlementRecord> ensured = settlementFluxRepo.findByIdMono(settlementId)
                .switchIfEmpty(Mono.defer(() -> settlementFluxRepo.saveMono(
                        new SettlementRecord(settlementId, new BigDecimal("850.00"), SettlementState.RESERVED)
                )));

        return ensured.flatMap(saved -> ReactiveOperatorsSupport.executeAllOperatorsDemo(
                "POC4-SETTLEMENT",
                settlementFluxRepo.findAllFlux().map(SettlementRecord::getSettlementId),
                settlementFluxRepo.countMono(),
                Mono.just(saved.getSettlementId()),
                Mono.fromCallable(() -> saved.getState().name() + ":" + saved.getAmount()),
                notifyClearingHouseWithWebClient(saved.getSettlementId(), saved.getAmount(), customExchange)
                        .map(ClearingHouseAck::status)
        ));
    }

    public void emitSettlementEvent(String settlementId, String amount, String status) {
        settlementSink.tryEmitNext(new SettlementStreamEvent(settlementId, amount, status, Instant.now().toString()));
    }

    public Flux<SettlementStreamEvent> streamSettlementEvents() {
        return settlementSink.asFlux();
    }

    public void subscribeSettlementEvents(Subscriber<? super SettlementStreamEvent> subscriber) {
        Publisher<SettlementStreamEvent> publisher = settlementSink.asFlux();
        publisher.subscribe(subscriber);
    }
}
