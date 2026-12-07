package com.banking.poc3.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc3.reactive.ReactivePartnerWebClientService;
import com.banking.poc3.reactive.ReactivePartnerWebClientService.PartnerDispatchAck;
import com.banking.poc3.reactive.ReactivePartnerWebClientService.PartnerDispatchRequest;
import com.banking.poc3.service.IntegrationSagaService;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/integration")
public class IntegrationController {

    public record IntegrationRequest(String idempotencyKey, String format, String payload, boolean failDelivery) {}

    private final IntegrationSagaService sagaService;
    private final ReactivePartnerWebClientService reactivePartner;

    public IntegrationController(
            IntegrationSagaService sagaService,
            ReactivePartnerWebClientService reactivePartner) {
        this.sagaService = sagaService;
        this.reactivePartner = reactivePartner;
    }

    @PostMapping("/execute")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public SagaInstance execute(@RequestBody IntegrationRequest req) {
        return sagaService.executeIntegration(req.idempotencyKey(), req.format(), req.payload(), req.failDelivery());
    }

    @PostMapping("/reactive/dispatch")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<PartnerDispatchAck> dispatchReactive(@RequestBody PartnerDispatchRequest req) {
        return reactivePartner.dispatchReactive(req, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "DISP-RX-1") String dispatchId) {
        return reactivePartner.executeReactiveIntegrationPipeline(dispatchId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchDispatches(@RequestParam(defaultValue = "") String q) {
        return reactivePartner.searchDispatches(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactivePartner.circuitBreakerStatus();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Flux<PartnerDispatchAck> streamDispatches() {
        return reactivePartner.streamDispatches();
    }
}
