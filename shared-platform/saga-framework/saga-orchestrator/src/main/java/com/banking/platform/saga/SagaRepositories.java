package com.banking.platform.saga;

import com.banking.platform.saga.SagaModels.*;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public final class SagaRepositories {

    private SagaRepositories() {}

    public interface SagaStateRepository extends JpaRepository<SagaInstance, String> {
        Optional<SagaInstance> findByIdempotencyKey(String idempotencyKey);
        List<SagaInstance> findByStatusIn(List<SagaStatus> statuses);
    }

    public interface SagaAuditRepository extends JpaRepository<SagaAuditEntry, Long> {
        List<SagaAuditEntry> findBySagaIdOrderByIdAsc(String sagaId);
    }

    public interface SagaDeadLetterRepository extends JpaRepository<SagaDeadLetter, Long> {
        List<SagaDeadLetter> findBySagaId(String sagaId);
    }
}
