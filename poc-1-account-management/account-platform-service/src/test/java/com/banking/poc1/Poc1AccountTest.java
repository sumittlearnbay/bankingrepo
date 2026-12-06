package com.banking.poc1;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.platform.saga.SagaRepositories.SagaStateRepository;
import com.banking.poc1.domain.AccountDomain.*;
import com.banking.poc1.service.OnboardingSagaService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:poc1db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@AutoConfigureMockMvc
class Poc1AccountTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("alice").build();
        }
    }

    @Autowired private OnboardingSagaService onboardingService;
    @Autowired private AccountRepository accountRepo;
    @Autowired private CustomerRepository customerRepo;
    @Autowired private SagaStateRepository sagaRepo;
    @Autowired private SagaOrchestrator orchestrator;
    @Autowired private MockMvc mockMvc;

    @Test
    void verifiesOnboardingSagaCompensationIdempotencyAndConcurrentUpdates() throws Exception {
        // 1. Happy path + idempotency
        SagaInstance ok = onboardingService.onboard("poc1-idem-1", "Alice Smith", "alice@bank.local", new BigDecimal("500.00"), false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = onboardingService.onboard("poc1-idem-1", "Alice Smith", "alice@bank.local", new BigDecimal("500.00"), false);
        assertEquals(ok.getSagaId(), dup.getSagaId());

        // 2. Concurrent balance updates using Virtual Threads + ReentrantLock
        String accountId = accountRepo.findAll().getFirst().getAccountId();
        int threads = 25;
        CountDownLatch latch = new CountDownLatch(threads);
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                exec.submit(() -> {
                    try {
                        onboardingService.adjustBalanceSafely(accountId, new BigDecimal("10.00"));
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
        }
        assertEquals(new BigDecimal("750.00"), accountRepo.findById(accountId).orElseThrow().getBalance());

        // 3. Failure compensation: activation fails -> account cancelled for manual review
        SagaInstance comp = onboardingService.onboard("poc1-idem-fail", "Bob Jones", "bob@bank.local", new BigDecimal("100.00"), true);
        assertEquals(SagaStatus.COMPENSATED, comp.getStatus());
        assertTrue(accountRepo.findAll().stream().anyMatch(a -> a.getStatus() == AccountStatus.CANCELLED_MANUAL_REVIEW));

        // 4. Restart recovery
        SagaInstance interrupted = SagaInstance.startNew(OnboardingSagaService.SAGA_TYPE, "poc1-recover-1", "carl@bank.local");
        interrupted.setStatus(SagaStatus.IN_PROGRESS);
        interrupted.setCurrentStepIndex(3); // Activate finished, Publish pending
        sagaRepo.save(interrupted);
        assertEquals(1, orchestrator.recoverInterruptedSagas(Map.of("accountId", accountId)));
        assertEquals(SagaStatus.COMPLETED, sagaRepo.findById(interrupted.getSagaId()).orElseThrow().getStatus());

        // 5. Security REST check
        mockMvc.perform(post("/api/v1/onboarding")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"rest-1\",\"fullName\":\"Eva\",\"email\":\"eva@bank.local\",\"initialDeposit\":200,\"simulateFailure\":false}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/onboarding")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"rest-1\",\"fullName\":\"Eva\",\"email\":\"eva@bank.local\",\"initialDeposit\":200,\"simulateFailure\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }
}
