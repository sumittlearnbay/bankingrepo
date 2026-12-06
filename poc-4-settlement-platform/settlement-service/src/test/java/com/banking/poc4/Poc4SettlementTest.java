package com.banking.poc4;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.platform.saga.SagaRepositories.SagaStateRepository;
import com.banking.poc4.domain.SettlementDomain.*;
import com.banking.poc4.service.SettlementSagaService;
import com.banking.poc4.xa.TwoPhaseCommitCoordinator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class Poc4SettlementTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("settlement-op").build();
        }
    }

    @Autowired private TwoPhaseCommitCoordinator xaCoordinator;
    @Autowired private SettlementSagaService settlementService;
    @Autowired private SettlementRepo settlementRepo;
    @Autowired private SettlementLedgerRepo ledgerRepo;
    @Autowired private SettlementOutboxRepo outboxRepo;
    @Autowired private SagaStateRepository sagaRepo;
    @Autowired private SagaOrchestrator orchestrator;

    @Test
    void verifiesXaTwoPhaseCommitRollbackAndCommitPlusSagaOutboxAndReconciliation() throws Exception {
        // 1. XA 2PC Happy Path (commits both DBs atomically)
        xaCoordinator.executeXaTwoPhaseCommit("XA-OK-1", new BigDecimal("5000.00"), false);
        assertTrue(xaCoordinator.existsInSettlementXa("XA-OK-1"));
        assertTrue(xaCoordinator.existsInLedgerXa("XA-OK-1"));

        // 2. XA 2PC Failure on Resource 2 (rolls back Resource 1 AND Resource 2!)
        assertThrows(IllegalStateException.class,
                () -> xaCoordinator.executeXaTwoPhaseCommit("XA-FAIL-1", new BigDecimal("9999.00"), true));
        assertFalse(xaCoordinator.existsInSettlementXa("XA-FAIL-1"));
        assertFalse(xaCoordinator.existsInLedgerXa("XA-FAIL-1"));

        // 3. Saga Happy Path + Duplicate Prevention + Outbox
        SagaInstance ok = settlementService.settle("settle-idem-1", "SET-1", new BigDecimal("1200.00"), false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = settlementService.settle("settle-idem-1", "SET-1", new BigDecimal("1200.00"), false);
        assertEquals(ok.getSagaId(), dup.getSagaId());
        assertFalse(outboxRepo.findByPublishedFalse().isEmpty());

        // 4. Saga Compensation on Reconciliation Failure
        SagaInstance comp = settlementService.settle("settle-idem-fail", "SET-2", new BigDecimal("800.00"), true);
        assertEquals(SagaStatus.COMPENSATED, comp.getStatus());
        assertEquals(SettlementState.COMPENSATED, settlementRepo.findById("SET-2").orElseThrow().getState());
        assertFalse(ledgerRepo.existsById("SET-2"));

        // 5. Financial Reconciliation + Comparison
        var report = settlementService.runFinancialReconciliation();
        assertTrue(report.balanced());
        assertEquals(new BigDecimal("1200.00"), report.totalSettled());
        assertEquals(3, settlementService.architectureComparison().size());

        // 6. Recovery after orchestrator restart
        SagaInstance crashed = SagaInstance.startNew(SettlementSagaService.SAGA_TYPE, "settle-crash-1", "SET-1");
        crashed.setStatus(SagaStatus.IN_PROGRESS);
        crashed.setCurrentStepIndex(3);
        sagaRepo.save(crashed);
        assertEquals(1, orchestrator.recoverInterruptedSagas(Map.of("failReconcile", false)));
        assertEquals(SagaStatus.COMPLETED, sagaRepo.findById(crashed.getSagaId()).orElseThrow().getStatus());
    }
}
