package com.banking.poc4.api;

import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.poc4.cloud.Poc4AwsCloudService;
import com.banking.poc4.cloud.Poc4AwsCloudService.Ec2DeploymentSnapshot;
import com.banking.poc4.cloud.Poc4AwsCloudService.SettlementLambdaResult;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService.ClearingHouseAck;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService.SettlementStreamEvent;
import com.banking.poc4.service.SettlementSagaService;
import com.banking.poc4.service.SettlementSagaService.ReconciliationReport;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/settlements")
public class SettlementController {

    public record SettleRequest(String idempotencyKey, String settlementId, BigDecimal amount, boolean failReconcile) {}
    public record SettlementBatchRunResponse(
            Long jobExecutionId,
            String jobName,
            String batchStatus,
            int indexedSettlementsCount,
            boolean reconciliationBalanced,
            String totalSettled,
            String lambdaStatus,
            String lambdaRequestId,
            String elasticIndex
    ) {}

    private final SettlementSagaService sagaService;
    private final ReactiveSettlementNotifierService reactiveNotifier;
    private final JobOperator jobOperator;
    private final Job settlementClearingJob;
    private final Poc4AwsCloudService cloudService;

    public SettlementController(
            SettlementSagaService sagaService,
            ReactiveSettlementNotifierService reactiveNotifier,
            JobOperator jobOperator,
            @Qualifier("settlementClearingJob") Job settlementClearingJob,
            Poc4AwsCloudService cloudService) {
        this.sagaService = sagaService;
        this.reactiveNotifier = reactiveNotifier;
        this.jobOperator = jobOperator;
        this.settlementClearingJob = settlementClearingJob;
        this.cloudService = cloudService;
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

    @PostMapping("/batch/clearing")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public SettlementBatchRunResponse runSettlementClearingBatch() throws Exception {
        JobExecution execution = jobOperator.start(
                settlementClearingJob,
                new JobParametersBuilder().addLong("run.id", System.nanoTime()).toJobParameters()
        );
        var ctx = execution.getExecutionContext();
        return new SettlementBatchRunResponse(
                execution.getId(),
                execution.getJobInstance().getJobName(),
                execution.getStatus().name(),
                ctx.containsKey("indexedSettlementsCount") ? ctx.getInt("indexedSettlementsCount") : 0,
                Boolean.parseBoolean(ctx.getString("reconciliationBalanced", "false")),
                ctx.getString("totalSettled", "0"),
                ctx.getString("lambdaStatus", "UNKNOWN"),
                ctx.getString("lambdaRequestId", "N/A"),
                ReactiveSettlementNotifierService.INDEX_NAME
        );
    }

    @PostMapping("/lambda/clearing")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Mono<SettlementLambdaResult> notifyClearingLambda(
            @RequestParam(defaultValue = "POC4-MANUAL-BATCH") String batchId,
            @RequestParam(defaultValue = "1") int recordsProcessed) {
        return cloudService.invokeSettlementClearingLambda(batchId, recordsProcessed, null);
    }

    @GetMapping("/cloud/status")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Ec2DeploymentSnapshot cloudStatus() {
        return cloudService.ec2DeploymentSnapshot();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public Flux<SettlementStreamEvent> streamSettlements() {
        return reactiveNotifier.streamSettlementEvents();
    }
}
