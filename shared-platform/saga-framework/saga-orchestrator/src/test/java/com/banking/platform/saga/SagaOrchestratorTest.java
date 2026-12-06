package com.banking.platform.saga;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaRepositories.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        classes = SagaOrchestratorTest.TestApp.class,
        properties = {
                "spring.datasource.url=jdbc:h2:mem:sagadb;DB_CLOSE_DELAY=-1",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.jpa.hibernate.ddl-auto=create-drop"
        }
)
class SagaOrchestratorTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @ComponentScan("com.banking.platform.saga")
    @EntityScan(basePackageClasses = SagaModels.class)
    @EnableJpaRepositories(basePackageClasses = SagaRepositories.class, considerNestedRepositories = true)
    static class TestApp {}

    @Autowired private SagaOrchestrator orchestrator;
    @Autowired private SagaStateRepository stateRepo;
    @Autowired private SagaAuditRepository auditRepo;
    @Autowired private SagaDeadLetterRepository dlqRepo;

    @Test
    void executesRetriesIdempotencyReverseCompensationTimeoutDlqAndRestartRecovery() {
        List<String> compensationOrder = new ArrayList<>();
        AtomicInteger transientTries = new AtomicInteger();

        SagaDefinition paymentDef = new SagaDefinition(
                "TEST_PAYMENT_SAGA",
                List.of(
                        new SagaStep("RESERVE_FUNDS", ctx -> StepResult.ok("RESERVED"), ctx -> compensationOrder.add("COMP_RESERVE")),
                        new SagaStep("DEBIT_SENDER", ctx -> {
                            if (transientTries.incrementAndGet() < 2) {
                                return StepResult.retryableFailure("Transient lock contention");
                            }
                            return StepResult.ok("DEBITED");
                        }, ctx -> compensationOrder.add("COMP_DEBIT")),
                        new SagaStep("CREDIT_LEDGER", ctx -> {
                            if (Boolean.TRUE.equals(ctx.attributes().get("failStep3"))) {
                                return StepResult.terminalFailure("Ledger unavailable");
                            }
                            return StepResult.ok("CREDITED");
                        }, ctx -> compensationOrder.add("COMP_CREDIT"))
                ),
                new RetryPolicy(3, Duration.ofMillis(10))
        );
        orchestrator.registerDefinition(paymentDef);

        // 1. Happy path with transient retry + idempotency
        SagaInstance ok = orchestrator.startOrGet("TEST_PAYMENT_SAGA", "idem-ok-1", "{}", Map.of("failStep3", false));
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = orchestrator.startOrGet("TEST_PAYMENT_SAGA", "idem-ok-1", "{}", Map.of("failStep3", false));
        assertEquals(ok.getSagaId(), dup.getSagaId());

        // 2. Step 3 failure -> reverse compensation (DEBIT then RESERVE)
        SagaInstance failed = orchestrator.startOrGet("TEST_PAYMENT_SAGA", "idem-fail-1", "{}", Map.of("failStep3", true));
        assertEquals(SagaStatus.COMPENSATED, failed.getStatus());
        assertEquals(List.of("COMP_DEBIT", "COMP_RESERVE"), compensationOrder);

        // 3. RecoveryManager resumes an interrupted IN_PROGRESS saga after restart
        SagaInstance crashSimulated = SagaInstance.startNew("TEST_PAYMENT_SAGA", "idem-crash-1", "{}");
        crashSimulated.setStatus(SagaStatus.IN_PROGRESS);
        crashSimulated.setCurrentStepIndex(1); // Steps 0 & 1 finished before crash
        stateRepo.save(crashSimulated);

        int recovered = orchestrator.recoverInterruptedSagas(Map.of("failStep3", false));
        assertEquals(1, recovered);
        assertEquals(SagaStatus.COMPLETED, stateRepo.findById(crashSimulated.getSagaId()).orElseThrow().getStatus());
        assertFalse(auditRepo.findBySagaIdOrderByIdAsc(failed.getSagaId()).isEmpty());

        // 4. Timeout + DeadLetterHandler when compensation itself fails
        SagaDefinition dlqDef = new SagaDefinition(
                "TEST_DLQ_SAGA",
                List.of(
                        new SagaStep("STEP_1", ctx -> StepResult.ok("OK"), ctx -> { throw new IllegalStateException("Compensation broken"); }),
                        new SagaStep("STEP_2_TIMEOUT", ctx -> { Thread.sleep(200); return StepResult.ok("LATE"); }, null, Duration.ofMillis(30))
                ),
                new RetryPolicy(1, Duration.ZERO)
        );
        orchestrator.registerDefinition(dlqDef);
        SagaInstance dlqInst = orchestrator.startOrGet("TEST_DLQ_SAGA", "idem-dlq-1", "{}", Map.of());
        assertEquals(SagaStatus.FAILED_DLQ, dlqInst.getStatus());
        assertEquals(1, dlqRepo.findBySagaId(dlqInst.getSagaId()).size());
    }
}
