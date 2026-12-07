package com.banking.poc2.api;

import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import com.banking.poc2.cloud.Poc2AwsCloudService;
import com.banking.poc2.cloud.Poc2AwsCloudService.Ec2DeploymentSnapshot;
import com.banking.poc2.cloud.Poc2AwsCloudService.LambdaInvocationResult;
import com.banking.poc2.domain.PaymentDomain.PaymentOrder;
import com.banking.poc2.domain.PaymentDomain.PaymentOrderRepository;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PaymentStreamEvent;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PreCheckQuote;
import com.banking.poc2.service.PaymentSagaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    public record PaymentRequest(
            @NotBlank String idempotencyKey,
            @NotBlank String senderAccount,
            @NotBlank String receiverAccount,
            @Positive BigDecimal amount,
            boolean failLedger) {}
    public record PagedPaymentsResponse(List<PaymentOrder> items, int page, int size, long totalElements, int totalPages, boolean hasNext) {}
    public record PaymentBatchRunResponse(
            Long jobExecutionId,
            String jobName,
            String batchStatus,
            int outboxRelayedCount,
            int indexedPaymentsCount,
            String lambdaStatus,
            String lambdaRequestId,
            String elasticIndex
    ) {}

    private final PaymentSagaService paymentSagaService;
    private final ReactivePaymentClientAndStreamService reactiveClient;
    private final PaymentOrderRepository paymentOrderRepo;
    private final JobOperator jobOperator;
    private final Job paymentReconciliationJob;
    private final Poc2AwsCloudService cloudService;

    public PaymentController(
            PaymentSagaService paymentSagaService,
            ReactivePaymentClientAndStreamService reactiveClient,
            PaymentOrderRepository paymentOrderRepo,
            JobOperator jobOperator,
            @Qualifier("paymentReconciliationJob") Job paymentReconciliationJob,
            Poc2AwsCloudService cloudService) {
        this.paymentSagaService = paymentSagaService;
        this.reactiveClient = reactiveClient;
        this.paymentOrderRepo = paymentOrderRepo;
        this.jobOperator = jobOperator;
        this.paymentReconciliationJob = paymentReconciliationJob;
        this.cloudService = cloudService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public SagaInstance initiate(@Valid @RequestBody PaymentRequest req) {
        SagaInstance instance = paymentSagaService.executePayment(
                req.idempotencyKey(), req.senderAccount(), req.receiverAccount(), req.amount(), req.failLedger());
        reactiveClient.emitPaymentEvent(new PaymentStreamEvent(
                instance.getSagaId(), req.senderAccount(), req.receiverAccount(),
                req.amount(), instance.getStatus().name(), Instant.now()));
        return instance;
    }

    @GetMapping("/reactive/quote")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<PreCheckQuote> reactiveQuote(@RequestParam String sender, @RequestParam BigDecimal amount) {
        return reactiveClient.evaluatePreCheckWithWebClient(sender, amount, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "PAY-RX-1") String paymentId) {
        return reactiveClient.executeReactivePaymentPipeline(paymentId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchPayments(@RequestParam(defaultValue = "") String q) {
        return reactiveClient.searchPayments(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactiveClient.circuitBreakerStatus();
    }

    @PostMapping("/batch/reconcile")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public PaymentBatchRunResponse runPaymentReconciliationBatch() throws Exception {
        JobExecution execution = jobOperator.start(
                paymentReconciliationJob,
                new JobParametersBuilder().addLong("run.id", System.nanoTime()).toJobParameters()
        );
        var ctx = execution.getExecutionContext();
        return new PaymentBatchRunResponse(
                execution.getId(),
                execution.getJobInstance().getJobName(),
                execution.getStatus().name(),
                ctx.containsKey("outboxRelayedCount") ? ctx.getInt("outboxRelayedCount") : 0,
                ctx.containsKey("indexedPaymentsCount") ? ctx.getInt("indexedPaymentsCount") : 0,
                ctx.getString("lambdaStatus", "UNKNOWN"),
                ctx.getString("lambdaRequestId", "N/A"),
                ReactivePaymentClientAndStreamService.INDEX_NAME
        );
    }

    @PostMapping("/lambda/notify")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<LambdaInvocationResult> notifyPaymentLambda(
            @RequestParam(defaultValue = "POC2-MANUAL-BATCH") String batchId,
            @RequestParam(defaultValue = "1") int recordsProcessed) {
        return cloudService.invokePaymentReconciliationLambda(batchId, recordsProcessed, null);
    }

    @GetMapping("/cloud/status")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Ec2DeploymentSnapshot cloudStatus() {
        return cloudService.ec2DeploymentSnapshot();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Flux<PaymentStreamEvent> streamPayments() {
        return reactiveClient.streamPayments();
    }

    @GetMapping("/page")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public PagedPaymentsResponse listPaymentsPaged(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int clamped = Math.min(Math.max(size, 1), 100);
        Page<PaymentOrder> slice = paymentOrderRepo.findAll(
                PageRequest.of(Math.max(page, 0), clamped, Sort.by(Sort.Direction.ASC, "paymentId")));
        return new PagedPaymentsResponse(
                slice.getContent(), slice.getNumber(), slice.getSize(),
                slice.getTotalElements(), slice.getTotalPages(), slice.hasNext());
    }
}
