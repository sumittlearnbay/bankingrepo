package com.banking.poc6.reactive;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.platform.search.ElasticBankingDocument;
import com.banking.poc6.domain.ItsmDomain.IncidentTicket;
import com.banking.poc6.domain.ItsmDomain.Severity;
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

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Service
public class ReactiveItsmNotifierService {

    public static final String INDEX_NAME = "poc6-incidents";
    public static final String CB_NAME = "poc6-pagerduty-cb";

    public record PagerDutyAck(String incidentId, String deliveryStatus, String channel) {}
    public record IncidentStreamEvent(String sagaId, String signalType, String status, String timestamp) {}

    private final WebClient webClient;
    private final IncidentFluxRepository incidentFluxRepo;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final BankingElasticSearchService elasticSearchService;
    private final Sinks.Many<IncidentStreamEvent> incidentSink = Sinks.many().multicast().onBackpressureBuffer(256, false);

    public ReactiveItsmNotifierService(
            WebClient.Builder builder,
            IncidentFluxRepository incidentFluxRepo,
            BankingCircuitBreakerService circuitBreakerService,
            BankingElasticSearchService elasticSearchService,
            @Value("${banking.poc6.pagerduty-url:http://localhost:8083}") String pagerDutyUrl) {
        this.webClient = builder.baseUrl(pagerDutyUrl).build();
        this.incidentFluxRepo = incidentFluxRepo;
        this.circuitBreakerService = circuitBreakerService;
        this.elasticSearchService = elasticSearchService;
    }

    public Mono<PagerDutyAck> notifyPagerDutyWithWebClient(
            String incidentId, String severity, ExchangeFunction customExchange) {
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        Mono<PagerDutyAck> upstream = client.post()
                .uri("/api/v1/integration/reactive/dispatch")
                .bodyValue(Map.of("partnerCode", "PAGERDUTY", "format", "JSON", "payload", incidentId + ":" + severity))
                .retrieve()
                .bodyToMono(PagerDutyAck.class)
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)));

        return circuitBreakerService.executeProtected(CB_NAME, upstream, ex ->
                        Mono.just(new PagerDutyAck(incidentId, "ESCALATED_FALLBACK", "WEBCLIENT_FALLBACK")))
                .doOnNext(ack -> emitIncidentEvent(incidentId, severity, ack.deliveryStatus()));
    }

    public Mono<ElasticBankingDocument> indexIncidentToElastic(String incidentId, String severity, String status, ExchangeFunction customExchange) {
        var doc = new ElasticBankingDocument(
                incidentId, "POC6", "INCIDENT_TICKET",
                "Incident " + incidentId + " (" + severity + ")",
                "AIOps auto-remediation & ServiceNow incident status=" + status,
                status, Instant.now(), Map.of("severity", severity));
        return elasticSearchService.indexDocument(INDEX_NAME, doc, customExchange);
    }

    public Mono<SearchResponse> searchIncidents(String query, ExchangeFunction customExchange) {
        return elasticSearchService.search(INDEX_NAME, query, customExchange);
    }

    public CircuitBreakerSnapshot circuitBreakerStatus() {
        return circuitBreakerService.snapshot(CB_NAME);
    }

    public Mono<ReactivePipelineResult> executeReactiveItsmPipeline(String incidentId, ExchangeFunction customExchange) {
        Mono<IncidentTicket> ensured = incidentFluxRepo.findByIdMono(incidentId)
                .switchIfEmpty(Mono.defer(() -> incidentFluxRepo.saveMono(
                        new IncidentTicket(incidentId, "FP-" + incidentId, "LATENCY_SPIKE", Severity.P1_CRITICAL)
                )));

        return ensured.flatMap(saved -> indexIncidentToElastic(saved.getIncidentId(), saved.getSeverity().name(), saved.getStatus().name(), customExchange)
                .then(ReactiveOperatorsSupport.executeAllOperatorsDemo(
                        "POC6-ITSM",
                        incidentFluxRepo.findAllFlux().map(IncidentTicket::getIncidentId),
                        incidentFluxRepo.countMono(),
                        Mono.just(saved.getIncidentId()),
                        Mono.fromCallable(() -> saved.getSeverity().name() + ":" + saved.getStatus().name()),
                        notifyPagerDutyWithWebClient(saved.getIncidentId(), saved.getSeverity().name(), customExchange)
                                .map(PagerDutyAck::deliveryStatus)
                )));
    }

    public void emitIncidentEvent(String sagaId, String signalType, String status) {
        incidentSink.tryEmitNext(new IncidentStreamEvent(sagaId, signalType, status, Instant.now().toString()));
    }

    public Flux<IncidentStreamEvent> streamIncidentEvents() {
        return incidentSink.asFlux();
    }

    public void subscribeIncidentEvents(Subscriber<? super IncidentStreamEvent> subscriber) {
        Publisher<IncidentStreamEvent> publisher = incidentSink.asFlux();
        publisher.subscribe(subscriber);
    }
}
