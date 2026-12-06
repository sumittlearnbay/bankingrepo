package com.banking.platform.saga;

import jakarta.persistence.*;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class SagaModels {

    private SagaModels() {}

    public enum SagaStatus {
        STARTED, IN_PROGRESS, COMPENSATING, COMPENSATED, COMPLETED, FAILED_DLQ
    }

    public record SagaContext(String sagaId, String correlationId, Map<String, Object> attributes) {}

    public record StepResult(boolean success, String detail, boolean retryable) {
        public static StepResult ok(String detail) { return new StepResult(true, detail, false); }
        public static StepResult retryableFailure(String detail) { return new StepResult(false, detail, true); }
        public static StepResult terminalFailure(String detail) { return new StepResult(false, detail, false); }
    }

    @FunctionalInterface
    public interface StepExecutor {
        StepResult execute(SagaContext context) throws Exception;
    }

    @FunctionalInterface
    public interface CompensationHandler {
        void compensate(SagaContext context) throws Exception;
    }

    public record SagaStep(
            String stepName,
            StepExecutor executor,
            CompensationHandler compensationHandler,
            Duration timeout
    ) {
        public SagaStep(String stepName, StepExecutor executor, CompensationHandler compensationHandler) {
            this(stepName, executor, compensationHandler, Duration.ofSeconds(5));
        }
    }

    public record RetryPolicy(int maxAttempts, Duration backoff) {
        public static RetryPolicy defaultPolicy() { return new RetryPolicy(3, Duration.ofMillis(25)); }
    }

    public record SagaDefinition(
            String sagaType,
            List<SagaStep> steps,
            RetryPolicy retryPolicy
    ) {}

    @Entity
    @Table(name = "saga_instances", indexes = {
            @Index(name = "idx_saga_idempotency", columnList = "idempotencyKey", unique = true),
            @Index(name = "idx_saga_status", columnList = "status")
    })
    public static class SagaInstance {
        @Id
        private String sagaId;
        private String sagaType;
        private String idempotencyKey;
        @Enumerated(EnumType.STRING)
        private SagaStatus status;
        private int currentStepIndex;
        @Lob
        private String payloadJson;
        private String failureReason;
        private Instant createdAt;
        private Instant updatedAt;

        public SagaInstance() {}

        public static SagaInstance startNew(String sagaType, String idempotencyKey, String payloadJson) {
            SagaInstance inst = new SagaInstance();
            inst.sagaId = UUID.randomUUID().toString();
            inst.sagaType = sagaType;
            inst.idempotencyKey = idempotencyKey;
            inst.status = SagaStatus.STARTED;
            inst.currentStepIndex = -1;
            inst.payloadJson = payloadJson;
            inst.createdAt = Instant.now();
            inst.updatedAt = inst.createdAt;
            return inst;
        }

        public String getSagaId() { return sagaId; }
        public String getSagaType() { return sagaType; }
        public String getIdempotencyKey() { return idempotencyKey; }
        public SagaStatus getStatus() { return status; }
        public void setStatus(SagaStatus status) { this.status = status; this.updatedAt = Instant.now(); }
        public int getCurrentStepIndex() { return currentStepIndex; }
        public void setCurrentStepIndex(int currentStepIndex) { this.currentStepIndex = currentStepIndex; this.updatedAt = Instant.now(); }
        public String getPayloadJson() { return payloadJson; }
        public String getFailureReason() { return failureReason; }
        public void setFailureReason(String failureReason) { this.failureReason = failureReason; this.updatedAt = Instant.now(); }
        public Instant getCreatedAt() { return createdAt; }
        public Instant getUpdatedAt() { return updatedAt; }
    }

    @Entity
    @Table(name = "saga_audit_history")
    public static class SagaAuditEntry {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String sagaId;
        private String stepName;
        private String action;
        private String detail;
        private Instant occurredAt;

        public SagaAuditEntry() {}

        public SagaAuditEntry(String sagaId, String stepName, String action, String detail) {
            this.sagaId = sagaId;
            this.stepName = stepName;
            this.action = action;
            this.detail = detail;
            this.occurredAt = Instant.now();
        }

        public Long getId() { return id; }
        public String getSagaId() { return sagaId; }
        public String getStepName() { return stepName; }
        public String getAction() { return action; }
        public String getDetail() { return detail; }
        public Instant getOccurredAt() { return occurredAt; }
    }

    @Entity
    @Table(name = "saga_dead_letters")
    public static class SagaDeadLetter {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String sagaId;
        private String sagaType;
        private String stepName;
        private String errorMessage;
        private Instant createdAt;

        public SagaDeadLetter() {}

        public SagaDeadLetter(String sagaId, String sagaType, String stepName, String errorMessage) {
            this.sagaId = sagaId;
            this.sagaType = sagaType;
            this.stepName = stepName;
            this.errorMessage = errorMessage;
            this.createdAt = Instant.now();
        }

        public Long getId() { return id; }
        public String getSagaId() { return sagaId; }
        public String getStepName() { return stepName; }
        public String getErrorMessage() { return errorMessage; }
    }
}
