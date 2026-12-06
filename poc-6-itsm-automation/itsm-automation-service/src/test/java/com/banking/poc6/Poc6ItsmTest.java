package com.banking.poc6;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.platform.saga.SagaRepositories.SagaAuditRepository;
import com.banking.poc6.domain.ItsmDomain.*;
import com.banking.poc6.service.IncidentAutomationSagaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class Poc6ItsmTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("sre-bot").build();
        }
    }

    @Autowired private IncidentAutomationSagaService itsmService;
    @Autowired private IncidentRepository incidentRepo;
    @Autowired private SagaAuditRepository auditRepo;

    @Test
    void verifiesHttp500DbPoolP1P2DeduplicationAndRecoveryAudit() {
        // 1. HTTP 500 storm -> P1 + auto-close + ServiceNow sysId + deduplication
        SagaInstance p1 = itsmService.handleAlert("fp-http500-poc2", "HTTP_500_STORM", false);
        assertEquals(SagaStatus.COMPLETED, p1.getStatus());
        SagaInstance dup = itsmService.handleAlert("fp-http500-poc2", "HTTP_500_STORM", false);
        assertEquals(p1.getSagaId(), dup.getSagaId());
        assertEquals(1, incidentRepo.count());
        assertEquals(Severity.P1_CRITICAL, incidentRepo.findAll().getFirst().getSeverity());

        // 2. Latency spike -> P2
        SagaInstance p2 = itsmService.handleAlert("fp-lat-poc3", "LATENCY_SPIKE", false);
        assertEquals(SagaStatus.COMPLETED, p2.getStatus());
        assertTrue(incidentRepo.findAll().stream().anyMatch(i -> i.getSeverity() == Severity.P2_HIGH));

        // 3. DB Pool exhaustion failing verification -> compensated & escalated manual + full audit trail
        SagaInstance failed = itsmService.handleAlert("fp-dbpool-poc4", "DB_POOL_EXHAUSTION", true);
        assertEquals(SagaStatus.COMPENSATED, failed.getStatus());
        assertTrue(incidentRepo.findAll().stream().anyMatch(i -> i.getStatus() == IncidentStatus.ESCALATED_MANUAL));
        assertFalse(auditRepo.findBySagaIdOrderByIdAsc(failed.getSagaId()).isEmpty());
    }
}
