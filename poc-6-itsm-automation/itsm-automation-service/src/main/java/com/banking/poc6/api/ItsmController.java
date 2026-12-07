package com.banking.poc6.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc6.domain.ItsmDomain.IncidentRepository;
import com.banking.poc6.domain.ItsmDomain.IncidentTicket;
import com.banking.poc6.reactive.ReactiveItsmNotifierService;
import com.banking.poc6.reactive.ReactiveItsmNotifierService.IncidentStreamEvent;
import com.banking.poc6.reactive.ReactiveItsmNotifierService.PagerDutyAck;
import com.banking.poc6.service.IncidentAutomationSagaService;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
@RequestMapping("/api/v1/incidents")
public class ItsmController {

    public record AlertRequest(String alertFingerprint, String signalType, boolean failVerification) {}

    private final IncidentAutomationSagaService sagaService;
    private final IncidentRepository incidentRepo;
    private final ReactiveItsmNotifierService reactiveNotifier;

    public ItsmController(
            IncidentAutomationSagaService sagaService,
            IncidentRepository incidentRepo,
            ReactiveItsmNotifierService reactiveNotifier) {
        this.sagaService = sagaService;
        this.incidentRepo = incidentRepo;
        this.reactiveNotifier = reactiveNotifier;
    }

    @PostMapping("/alerts")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public SagaInstance handleAlert(@RequestBody AlertRequest req) {
        SagaInstance res = sagaService.handleAlert(req.alertFingerprint(), req.signalType(), req.failVerification());
        reactiveNotifier.emitIncidentEvent(res.getSagaId(), req.signalType(), res.getStatus().name());
        return res;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public List<IncidentTicket> listIncidents() {
        return incidentRepo.findAll();
    }

    @PostMapping("/reactive/notify")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<PagerDutyAck> notifyReactive(@RequestParam String incidentId, @RequestParam String severity) {
        return reactiveNotifier.notifyPagerDutyWithWebClient(incidentId, severity, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "INC-RX-1") String incidentId) {
        return reactiveNotifier.executeReactiveItsmPipeline(incidentId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchIncidents(@RequestParam(defaultValue = "") String q) {
        return reactiveNotifier.searchIncidents(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactiveNotifier.circuitBreakerStatus();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Flux<IncidentStreamEvent> streamIncidents() {
        return reactiveNotifier.streamIncidentEvents();
    }
}
