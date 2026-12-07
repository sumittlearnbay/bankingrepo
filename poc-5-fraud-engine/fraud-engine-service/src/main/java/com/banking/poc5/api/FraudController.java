package com.banking.poc5.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc5.reactive.ReactiveFraudBridgeService;
import com.banking.poc5.reactive.ReactiveFraudBridgeService.FraudStreamEvent;
import com.banking.poc5.reactive.ReactiveFraudBridgeService.ReactiveRiskScore;
import com.banking.poc5.service.FraudReviewSagaService;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/v1/fraud")
public class FraudController {

    public record FraudReviewRequest(String idempotencyKey, String accountId, boolean analystRejected) {}

    private final FraudReviewSagaService sagaService;
    private final ReactiveFraudBridgeService reactiveBridge;

    public FraudController(FraudReviewSagaService sagaService, ReactiveFraudBridgeService reactiveBridge) {
        this.sagaService = sagaService;
        this.reactiveBridge = reactiveBridge;
    }

    @PostMapping("/review")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public SagaInstance review(@RequestBody FraudReviewRequest req) {
        var attrs = new ConcurrentHashMap<String, Object>();
        SagaInstance res = sagaService.reviewTransaction(req.idempotencyKey(), req.accountId(), req.analystRejected(), attrs);
        int score = (int) attrs.getOrDefault("riskScore", 90);
        reactiveBridge.emitFraudEvent(res.getSagaId(), req.accountId(), score, res.getStatus().name());
        return res;
    }

    @PostMapping("/reactive/score")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<ReactiveRiskScore> reactiveScore(@RequestParam String accountId, @RequestParam BigDecimal amount) {
        return reactiveBridge.scoreWithReactiveEngineWebClient(accountId, amount, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "CASE-RX-1") String caseId) {
        return reactiveBridge.executeReactiveFraudPipeline(caseId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchFraudCases(@RequestParam(defaultValue = "") String q) {
        return reactiveBridge.searchFraudCases(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactiveBridge.circuitBreakerStatus();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Flux<FraudStreamEvent> streamFraud() {
        return reactiveBridge.streamFraudEvents();
    }
}
