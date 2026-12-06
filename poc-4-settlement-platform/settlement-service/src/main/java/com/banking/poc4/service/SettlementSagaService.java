package com.banking.poc4.service;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.poc4.domain.SettlementDomain.*;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class SettlementSagaService {

    public static final String SAGA_TYPE = "POC4_SETTLEMENT";
    private final SagaOrchestrator orchestrator;
    private final SettlementRepo settlementRepo;
    private final SettlementLedgerRepo ledgerRepo;
    private final SettlementOutboxRepo outboxRepo;

    public SettlementSagaService(
            SagaOrchestrator orchestrator,
            SettlementRepo settlementRepo,
            SettlementLedgerRepo ledgerRepo,
            SettlementOutboxRepo outboxRepo) {
        this.orchestrator = orchestrator;
        this.settlementRepo = settlementRepo;
        this.ledgerRepo = ledgerRepo;
        this.outboxRepo = outboxRepo;
    }

    @PostConstruct
    void init() {
        orchestrator.registerDefinition(new SagaDefinition(
                SAGA_TYPE,
                List.of(
                        new SagaStep("RESERVE_FUNDS", this::reserveFunds, this::compensateReservation),
                        new SagaStep("EXECUTE_SETTLEMENT", this::executeSettlement, null),
                        new SagaStep("POST_LEDGER", this::postLedger, this::compensateLedger),
                        new SagaStep("RECONCILE", this::reconcileStep, null),
                        new SagaStep("CONFIRM", ctx -> StepResult.ok("CONFIRMED"), null)
                ),
                RetryPolicy.defaultPolicy()
        ));
    }

    public SagaInstance settle(String idempotencyKey, String settlementId, BigDecimal amount, boolean failReconcile) {
        Map<String, Object> attrs = new ConcurrentHashMap<>();
        attrs.put("settlementId", settlementId);
        attrs.put("amount", amount);
        attrs.put("failReconcile", failReconcile);
        return orchestrator.startOrGet(SAGA_TYPE, idempotencyKey, settlementId, attrs);
    }

    private StepResult reserveFunds(SagaContext ctx) {
        String id = (String) ctx.attributes().get("settlementId");
        BigDecimal amt = (BigDecimal) ctx.attributes().get("amount");
        settlementRepo.save(new SettlementRecord(id, amt, SettlementState.RESERVED));
        return StepResult.ok("RESERVED");
    }

    private void compensateReservation(SagaContext ctx) {
        String id = (String) ctx.attributes().get("settlementId");
        settlementRepo.findById(id).ifPresent(r -> {
            r.setState(SettlementState.COMPENSATED);
            settlementRepo.save(r);
        });
    }

    @Transactional
    protected StepResult executeSettlement(SagaContext ctx) {
        String id = (String) ctx.attributes().get("settlementId");
        settlementRepo.findById(id).ifPresent(r -> {
            r.setState(SettlementState.SETTLED);
            settlementRepo.save(r);
        });
        outboxRepo.save(new SettlementOutbox(id));
        return StepResult.ok("SETTLED");
    }

    private StepResult postLedger(SagaContext ctx) {
        String id = (String) ctx.attributes().get("settlementId");
        BigDecimal amt = (BigDecimal) ctx.attributes().get("amount");
        ledgerRepo.save(new SettlementLedgerEntry(id, amt));
        return StepResult.ok("LEDGER_POSTED");
    }

    private void compensateLedger(SagaContext ctx) {
        String id = (String) ctx.attributes().get("settlementId");
        ledgerRepo.deleteById(id);
    }

    private StepResult reconcileStep(SagaContext ctx) {
        if (Boolean.TRUE.equals(ctx.attributes().get("failReconcile"))) {
            return StepResult.terminalFailure("Reconciliation mismatch");
        }
        return StepResult.ok("RECONCILED");
    }

    public record ReconciliationReport(BigDecimal totalSettled, BigDecimal totalLedger, boolean balanced) {}

    public ReconciliationReport runFinancialReconciliation() {
        BigDecimal settled = settlementRepo.findAll().stream()
                .filter(s -> s.getState() == SettlementState.SETTLED)
                .map(SettlementRecord::getAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal ledger = ledgerRepo.findAll().stream()
                .map(SettlementLedgerEntry::getPostedAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new ReconciliationReport(settled, ledger, settled.compareTo(ledger) == 0);
    }

    public Map<String, Map<String, String>> architectureComparison() {
        return Map.of(
                "XA_2PC", Map.of("consistency", "Strong ACID", "availability", "Lower (blocking locks)", "useCase", "Same-DC compatible XA DBs"),
                "SAGA", Map.of("consistency", "Eventual + Compensation", "availability", "High", "useCase", "Independent microservices"),
                "OUTBOX", Map.of("consistency", "Atomic DB + At-least-once Event", "availability", "High", "useCase", "Reliable DB-to-Kafka publishing")
        );
    }
}
