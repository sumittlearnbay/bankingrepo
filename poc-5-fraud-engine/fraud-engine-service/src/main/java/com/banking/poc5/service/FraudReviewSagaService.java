package com.banking.poc5.service;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaOrchestrator;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class FraudReviewSagaService {

    public static final String SAGA_TYPE = "POC5_FRAUD_REVIEW";
    private final SagaOrchestrator orchestrator;

    public FraudReviewSagaService(SagaOrchestrator orchestrator) {
        this.orchestrator = orchestrator;
    }

    @PostConstruct
    void init() {
        orchestrator.registerDefinition(new SagaDefinition(
                SAGA_TYPE,
                List.of(
                        new SagaStep("DETECT", ctx -> StepResult.ok("DETECTED"), null),
                        new SagaStep("SCORE", this::parallelRiskScore, null),
                        new SagaStep("HOLD", ctx -> {
                            ctx.attributes().put("accountHeld", true);
                            return StepResult.ok("FUNDS_HELD");
                        }, ctx -> ctx.attributes().put("accountHeld", false)),
                        new SagaStep("REVIEW", ctx -> {
                            if (Boolean.TRUE.equals(ctx.attributes().get("analystRejected"))) {
                                return StepResult.terminalFailure("Analyst flagged false positive / reject hold");
                            }
                            return StepResult.ok("ANALYST_APPROVED");
                        }, null),
                        new SagaStep("DECISION", ctx -> StepResult.ok("FRAUD_CONFIRMED"), null)
                ),
                RetryPolicy.defaultPolicy()
        ));
    }

    private StepResult parallelRiskScore(SagaContext ctx) throws InterruptedException {
        AtomicInteger totalScore = new AtomicInteger();
        CountDownLatch latch = new CountDownLatch(3);
        try (var vt = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<Void>> rules = List.of(
                    CompletableFuture.runAsync(() -> { totalScore.addAndGet(30); latch.countDown(); }, vt),
                    CompletableFuture.runAsync(() -> { totalScore.addAndGet(35); latch.countDown(); }, vt),
                    CompletableFuture.runAsync(() -> { totalScore.addAndGet(25); latch.countDown(); }, vt)
            );
            latch.await();
            CompletableFuture.allOf(rules.toArray(CompletableFuture[]::new)).join();
        }
        ctx.attributes().put("riskScore", totalScore.get());
        return StepResult.ok("SCORE=" + totalScore.get());
    }

    public SagaInstance reviewTransaction(String idempotencyKey, String accountId, boolean analystRejected, Map<String, Object> attrsOut) {
        attrsOut.put("accountId", accountId);
        attrsOut.put("analystRejected", analystRejected);
        return orchestrator.startOrGet(SAGA_TYPE, idempotencyKey, accountId, attrsOut);
    }
}
