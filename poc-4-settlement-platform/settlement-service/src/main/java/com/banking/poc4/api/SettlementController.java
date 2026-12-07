package com.banking.poc4.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService.ClearingHouseAck;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService.SettlementStreamEvent;
import com.banking.poc4.service.SettlementSagaService;
import com.banking.poc4.service.SettlementSagaService.ReconciliationReport;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/settlements")
public class SettlementController {

    public record SettleRequest(String idempotencyKey, String settlementId, BigDecimal amount, boolean failReconcile) {}

    private final SettlementSagaService sagaService;
    private final ReactiveSettlementNotifierService reactiveNotifier;

    public SettlementController(
            SettlementSagaService sagaService,
            ReactiveSettlementNotifierService reactiveNotifier) {
        this.sagaService = sagaService;
        this.reactiveNotifier = reactiveNotifier;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public SagaInstance settle(@RequestBody SettleRequest req) {
        SagaInstance res = sagaService.settle(req.idempotencyKey(), req.settlementId(), req.amount(), req.failReconcile());
        reactiveNotifier.emitSettlementEvent(req.settlementId(), req.amount().toPlainString(), res.getStatus().name());
        return res;
    }

    @GetMapping("/reconcile")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public ReconciliationReport reconcile() {
        return sagaService.runFinancialReconciliation();
    }

    @PostMapping("/reactive/notify")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<ClearingHouseAck> notifyReactive(@RequestParam String settlementId, @RequestParam BigDecimal amount) {
        return reactiveNotifier.notifyClearingHouseWithWebClient(settlementId, amount, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "SET-RX-1") String settlementId) {
        return reactiveNotifier.executeReactiveSettlementPipeline(settlementId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchSettlements(@RequestParam(defaultValue = "") String q) {
        return reactiveNotifier.searchSettlements(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactiveNotifier.circuitBreakerStatus();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Flux<SettlementStreamEvent> streamSettlements() {
        return reactiveNotifier.streamSettlementEvents();
    }
}
