package com.banking.poc3.reactive;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class ReactivePartnerWebClientService {

    public record PartnerDispatchRequest(String partnerCode, String format, String payload) {}
    public record PartnerDispatchAck(String dispatchId, String partnerCode, String status, String channel, Instant timestamp) {}

    private final WebClient webClient;
    private final Sinks.Many<PartnerDispatchAck> dispatchSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactivePartnerWebClientService(
            WebClient.Builder builder,
            @Value("${banking.poc3.partner-gateway-url:http://localhost:8080}") String partnerUrl) {
        this.webClient = builder.baseUrl(partnerUrl).build();
    }

    public Mono<PartnerDispatchAck> dispatchReactive(PartnerDispatchRequest req, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        return client.post()
                .uri("/partner/inbound")
                .bodyValue(Map.of("partner", req.partnerCode(), "format", req.format(), "payload", req.payload()))
                .retrieve()
                .bodyToMono(PartnerDispatchAck.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.max(1))
                .onErrorResume(ex -> Mono.just(new PartnerDispatchAck(
                        "DLQ-" + UUID.randomUUID().toString().substring(0, 8),
                        req.partnerCode(),
                        "QUEUED_DLQ_FALLBACK",
                        "WEBCLIENT_RESILIENT",
                        Instant.now()
                )))
                .doOnNext(dispatchSink::tryEmitNext);
    }

    public Flux<PartnerDispatchAck> streamDispatches() {
        return dispatchSink.asFlux();
    }
}
