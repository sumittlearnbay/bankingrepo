package com.banking.poc5.reactive.api;

import com.banking.poc5.reactive.service.ReactiveFraudScoringService;
import com.banking.poc5.reactive.service.ReactiveFraudScoringService.FraudAlertEvent;
import com.banking.poc5.reactive.service.ReactiveFraudScoringService.FraudEvaluationRequest;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.poc5.reactive.service.ReactiveFraudScoringService.ReactiveFraudPipelineReport;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/fraud/reactive")
public class ReactiveFraudController {

    private final ReactiveFraudScoringService scoringService;

    public ReactiveFraudController(ReactiveFraudScoringService scoringService) {
        this.scoringService = scoringService;
    }

    @PostMapping("/evaluate")
    public Mono<FraudAlertEvent> evaluate(@Valid @RequestBody Mono<FraudEvaluationRequest> requestMono) {
        return requestMono.flatMap(scoringService::evaluateTransaction);
    }

    @GetMapping("/pipeline")
    public Mono<ReactiveFraudPipelineReport> pipeline(@RequestParam(defaultValue = "ACC-RX-1") String accountId) {
        return scoringService.executeReactiveOperatorsPipeline(accountId);
    }

    @GetMapping("/search")
    public Mono<SearchResponse> search(@RequestParam(defaultValue = "") String q) {
        return scoringService.searchAlerts(q);
    }

    @GetMapping("/circuit-breaker")
    public CircuitBreakerSnapshot circuitBreaker() {
        return scoringService.circuitBreakerStatus();
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<FraudAlertEvent> streamLiveAlerts() {
        return scoringService.streamAlerts();
    }
}
