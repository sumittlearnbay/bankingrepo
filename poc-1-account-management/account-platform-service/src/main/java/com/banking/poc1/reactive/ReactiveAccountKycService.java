package com.banking.poc1.reactive;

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

@Service
public class ReactiveAccountKycService {

    public record KycExternalCheck(String email, String decision, String provider) {}
    public record AccountStreamEvent(String accountId, String status, String timestamp) {}

    private final WebClient webClient;
    private final Sinks.Many<AccountStreamEvent> eventSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveAccountKycService(
            WebClient.Builder builder,
            @Value("${banking.poc1.kyc-url:http://localhost:8083}") String kycUrl) {
        this.webClient = builder.baseUrl(kycUrl).build();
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

    public void emitAccountEvent(String accountId, String status) {
        eventSink.tryEmitNext(new AccountStreamEvent(accountId, status, Instant.now().toString()));
    }

    public Flux<AccountStreamEvent> streamAccountEvents() {
        return eventSink.asFlux();
    }
}
