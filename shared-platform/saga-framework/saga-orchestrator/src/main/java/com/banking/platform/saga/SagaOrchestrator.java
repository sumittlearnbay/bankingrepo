package com.banking.platform.saga;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaRepositories.*;
import com.banking.platform.saga.SagaSupportComponents.*;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeoutException;

@Service
public class SagaOrchestrator {

    private final SagaStateRepository stateRepo;
    private final SagaAuditRepository auditRepo;
    private final IdempotencyManager idempotencyManager;
    private final TimeoutHandler timeoutHandler;
    private final DeadLetterHandler deadLetterHandler;
    private final SagaEventPublisher eventPublisher;
    private final Map<String, SagaDefinition> definitions = new ConcurrentHashMap<>();

    public SagaOrchestrator(
            SagaStateRepository stateRepo,
            SagaAuditRepository auditRepo,
            IdempotencyManager idempotencyManager,
            TimeoutHandler timeoutHandler,
            DeadLetterHandler deadLetterHandler,
            SagaEventPublisher eventPublisher) {
        this.stateRepo = stateRepo;
        this.auditRepo = auditRepo;
        this.idempotencyManager = idempotencyManager;
        this.timeoutHandler = timeoutHandler;
        this.deadLetterHandler = deadLetterHandler;
        this.eventPublisher = eventPublisher;
    }

    public void registerDefinition(SagaDefinition definition) {
        definitions.put(definition.sagaType(), definition);
    }

    public SagaInstance startOrGet(String sagaType, String idempotencyKey, String payloadJson, Map<String, Object> attrs) {
        var existing = idempotencyManager.findExisting(idempotencyKey);
        if (existing.isPresent()) {
            auditRepo.save(new SagaAuditEntry(existing.get().getSagaId(), "ORCHESTRATOR", "IDEMPOTENT_HIT", idempotencyKey));
            return existing.get();
        }
        SagaDefinition def = requireDefinition(sagaType);
        SagaInstance instance = stateRepo.save(SagaInstance.startNew(sagaType, idempotencyKey, payloadJson));
        auditRepo.save(new SagaAuditEntry(instance.getSagaId(), "ORCHESTRATOR", "STARTED", sagaType));
        eventPublisher.publish(new SagaLifecycleEvent(instance.getSagaId(), sagaType, SagaStatus.STARTED, "Started"));
        return driveForward(instance, def, attrs);
    }

    /**
     * RecoveryManager entry point: resumes IN_PROGRESS or COMPENSATING sagas after orchestrator restart.
     */
    public int recoverInterruptedSagas(Map<String, Object> recoveryAttrs) {
        List<SagaInstance> interrupted = stateRepo.findByStatusIn(List.of(SagaStatus.IN_PROGRESS, SagaStatus.COMPENSATING));
        for (SagaInstance inst : interrupted) {
            SagaDefinition def = requireDefinition(inst.getSagaType());
            auditRepo.save(new SagaAuditEntry(inst.getSagaId(), "RECOVERY_MANAGER", "RESUMING", inst.getStatus().name()));
            if (inst.getStatus() == SagaStatus.COMPENSATING) {
                compensateFrom(inst, def, inst.getCurrentStepIndex(), recoveryAttrs, "Recovered during compensation");
            } else {
                driveForward(inst, def, recoveryAttrs);
            }
        }
        return interrupted.size();
    }

    private SagaInstance driveForward(SagaInstance instance, SagaDefinition def, Map<String, Object> attrs) {
        instance.setStatus(SagaStatus.IN_PROGRESS);
        stateRepo.save(instance);

        SagaContext ctx = new SagaContext(instance.getSagaId(), instance.getIdempotencyKey(), attrs);
        int startIndex = instance.getCurrentStepIndex() + 1;

        for (int i = startIndex; i < def.steps().size(); i++) {
            SagaStep step = def.steps().get(i);
            StepResult result = executeWithRetry(instance, step, def.retryPolicy(), ctx);
            if (result.success()) {
                instance.setCurrentStepIndex(i);
                stateRepo.save(instance);
                auditRepo.save(new SagaAuditEntry(instance.getSagaId(), step.stepName(), "STEP_COMPLETED", result.detail()));
            } else {
                auditRepo.save(new SagaAuditEntry(instance.getSagaId(), step.stepName(), "STEP_FAILED", result.detail()));
                return compensateFrom(instance, def, i - 1, attrs, result.detail());
            }
        }

        instance.setStatus(SagaStatus.COMPLETED);
        stateRepo.save(instance);
        auditRepo.save(new SagaAuditEntry(instance.getSagaId(), "ORCHESTRATOR", "COMPLETED", "All steps succeeded"));
        eventPublisher.publish(new SagaLifecycleEvent(instance.getSagaId(), def.sagaType(), SagaStatus.COMPLETED, "Completed"));
        return instance;
    }

    private StepResult executeWithRetry(SagaInstance instance, SagaStep step, RetryPolicy policy, SagaContext ctx) {
        int maxAttempts = policy != null ? policy.maxAttempts() : 1;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                StepResult res = timeoutHandler.executeWithTimeout(step, ctx);
                if (res.success() || !res.retryable() || attempt == maxAttempts) {
                    return res;
                }
                auditRepo.save(new SagaAuditEntry(instance.getSagaId(), step.stepName(), "RETRY_SCHEDULED", "Attempt " + attempt));
                if (policy != null && policy.backoff().toMillis() > 0) {
                    Thread.sleep(policy.backoff().toMillis());
                }
            } catch (TimeoutException te) {
                if (attempt == maxAttempts) {
                    return StepResult.terminalFailure("Timeout after " + attempt + " attempts");
                }
            } catch (Exception ex) {
                if (attempt == maxAttempts) {
                    return StepResult.terminalFailure(ex.getMessage());
                }
            }
        }
        return StepResult.terminalFailure("Exhausted retries");
    }

    private SagaInstance compensateFrom(
            SagaInstance instance, SagaDefinition def, int lastCompletedIndex, Map<String, Object> attrs, String reason) {
        instance.setStatus(SagaStatus.COMPENSATING);
        instance.setFailureReason(reason);
        stateRepo.save(instance);
        SagaContext ctx = new SagaContext(instance.getSagaId(), instance.getIdempotencyKey(), attrs);

        for (int i = lastCompletedIndex; i >= 0; i--) {
            SagaStep step = def.steps().get(i);
            if (step.compensationHandler() != null) {
                try {
                    step.compensationHandler().compensate(ctx);
                    auditRepo.save(new SagaAuditEntry(instance.getSagaId(), step.stepName(), "COMPENSATED", "Reversed step"));
                } catch (Exception compEx) {
                    instance.setStatus(SagaStatus.FAILED_DLQ);
                    stateRepo.save(instance);
                    deadLetterHandler.recordDeadLetter(instance, step.stepName(), compEx.getMessage());
                    eventPublisher.publish(new SagaLifecycleEvent(instance.getSagaId(), def.sagaType(), SagaStatus.FAILED_DLQ, compEx.getMessage()));
                    return instance;
                }
            }
        }

        instance.setStatus(SagaStatus.COMPENSATED);
        stateRepo.save(instance);
        auditRepo.save(new SagaAuditEntry(instance.getSagaId(), "ORCHESTRATOR", "COMPENSATED", reason));
        eventPublisher.publish(new SagaLifecycleEvent(instance.getSagaId(), def.sagaType(), SagaStatus.COMPENSATED, reason));
        return instance;
    }

    private SagaDefinition requireDefinition(String sagaType) {
        SagaDefinition def = definitions.get(sagaType);
        if (def == null) {
            throw new IllegalArgumentException("No SagaDefinition registered for type: " + sagaType);
        }
        return def;
    }
}
