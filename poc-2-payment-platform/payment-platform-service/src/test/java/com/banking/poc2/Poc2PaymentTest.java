package com.banking.poc2;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.poc2.domain.PaymentDomain.*;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import com.banking.poc2.service.PaymentSagaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:poc2db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
class Poc2PaymentTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("alice").build();
        }
    }

    @Autowired private PaymentSagaService paymentService;
    @Autowired private WalletRepository walletRepo;
    @Autowired private OutboxRepository outboxRepo;
    @Autowired private ReactivePaymentClientAndStreamService reactivePaymentService;

    @Test
    void verifiesIdempotencyConcurrentDebitsLedgerCompensationAndOutboxRecovery() throws InterruptedException {
        walletRepo.save(new WalletAccount("W-SENDER", new BigDecimal("1000.00")));
        walletRepo.save(new WalletAccount("W-RECEIVER", new BigDecimal("100.00")));

        // 1. Happy path + duplicate idempotency
        SagaInstance ok = paymentService.executePayment("pay-idem-1", "W-SENDER", "W-RECEIVER", new BigDecimal("100.00"), false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = paymentService.executePayment("pay-idem-1", "W-SENDER", "W-RECEIVER", new BigDecimal("100.00"), false);
        assertEquals(ok.getSagaId(), dup.getSagaId());
        assertEquals(new BigDecimal("900.00"), walletRepo.findById("W-SENDER").orElseThrow().getAvailableBalance());

        // 2. Ledger failure -> reverse compensation restores sender & receiver balances
        SagaInstance compensated = paymentService.executePayment("pay-fail-ledger", "W-SENDER", "W-RECEIVER", new BigDecimal("200.00"), true);
        assertEquals(SagaStatus.COMPENSATED, compensated.getStatus());
        assertEquals(new BigDecimal("900.00"), walletRepo.findById("W-SENDER").orElseThrow().getAvailableBalance());
        assertEquals(new BigDecimal("200.00"), walletRepo.findById("W-RECEIVER").orElseThrow().getAvailableBalance());

        // 3. Concurrent debit storm (10 virtual threads trying $200 each against $900 -> max 4 succeed, 0 negative!)
        int threads = 10;
        CountDownLatch latch = new CountDownLatch(threads);
        AtomicInteger succeeded = new AtomicInteger();
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                final int idx = i;
                exec.submit(() -> {
                    try {
                        SagaInstance res = paymentService.executePayment(
                                "concurrent-" + idx, "W-SENDER", "W-RECEIVER", new BigDecimal("200.00"), false);
                        if (res.getStatus() == SagaStatus.COMPLETED) {
                            succeeded.incrementAndGet();
                        }
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
        }
        assertEquals(4, succeeded.get());
        assertEquals(new BigDecimal("100.00"), walletRepo.findById("W-SENDER").orElseThrow().getAvailableBalance());

        // 4. Outbox recovery
        int relayed = paymentService.relayPendingOutbox();
        assertTrue(relayed >= 5);
        assertTrue(outboxRepo.findByStatus(OutboxStatus.PENDING).isEmpty());
    }

    @Test
    void verifiesReactiveWebClientPreCheckAndFluxStream() {
        ExchangeFunction stubOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"sender\":\"W-SENDER\",\"amount\":250,\"status\":\"APPROVED\",\"riskScore\":12,\"source\":\"WEBCLIENT_OK\"}")
                .build());

        StepVerifier.create(reactivePaymentService.evaluatePreCheckWithWebClient("W-SENDER", new BigDecimal("250"), stubOk))
                .assertNext(q -> {
                    assertEquals("APPROVED", q.status());
                    assertEquals("WEBCLIENT_OK", q.source());
                }).verifyComplete();

        ExchangeFunction stubFail = req -> Mono.error(new RuntimeException("Downstream FX offline"));
        StepVerifier.create(reactivePaymentService.evaluatePreCheckWithWebClient("W-SENDER", new BigDecimal("15000"), stubFail))
                .assertNext(q -> {
                    assertEquals("REVIEW_FALLBACK", q.status());
                    assertEquals("WEBCLIENT_FALLBACK", q.source());
                }).verifyComplete();
    }
}
