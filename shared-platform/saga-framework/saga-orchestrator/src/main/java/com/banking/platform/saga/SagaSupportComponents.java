package com.banking.platform.saga;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaRepositories.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public final class SagaSupportComponents {

    private SagaSupportComponents() {}

    public record SagaLifecycleEvent(String sagaId, String sagaType, SagaStatus status, String detail) {}

    public interface SagaEventPublisher {
        void publish(SagaLifecycleEvent event);
    }

    @Component
    public static class SpringSagaEventPublisher implements SagaEventPublisher {
        private final ApplicationEventPublisher publisher;

        public SpringSagaEventPublisher(ApplicationEventPublisher publisher) {
            this.publisher = publisher;
        }

        @Override
        public void publish(SagaLifecycleEvent event) {
            publisher.publishEvent(event);
        }
    }

    @Component
    public static class IdempotencyManager {
        private final SagaStateRepository stateRepo;

        public IdempotencyManager(SagaStateRepository stateRepo) {
            this.stateRepo = stateRepo;
        }

        public Optional<SagaInstance> findExisting(String idempotencyKey) {
            return stateRepo.findByIdempotencyKey(idempotencyKey);
        }
    }

    @Component
    public static class TimeoutHandler {
        private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

        public StepResult executeWithTimeout(SagaStep step, SagaContext context) throws Exception {
            Duration timeout = step.timeout() != null ? step.timeout() : Duration.ofSeconds(5);
            CompletableFuture<StepResult> future = CompletableFuture.supplyAsync(() -> {
                try {
                    return step.executor().execute(context);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }, executor);
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @Component
    public static class DeadLetterHandler {
        private final SagaDeadLetterRepository dlqRepo;
        private final SagaAuditRepository auditRepo;

        public DeadLetterHandler(SagaDeadLetterRepository dlqRepo, SagaAuditRepository auditRepo) {
            this.dlqRepo = dlqRepo;
            this.auditRepo = auditRepo;
        }

        public void recordDeadLetter(SagaInstance instance, String stepName, String error) {
            dlqRepo.save(new SagaDeadLetter(instance.getSagaId(), instance.getSagaType(), stepName, error));
            auditRepo.save(new SagaAuditEntry(instance.getSagaId(), stepName, "DEAD_LETTERED", error));
        }
    }
}
