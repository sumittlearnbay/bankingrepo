package com.banking.poc2;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.poc2.domain.PaymentDomain.*;
import com.banking.poc2.grpc.PaymentGrpcServiceImpl;
import com.banking.poc2.grpc.proto.*;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.poc2.reactive.PaymentFluxRepository;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import com.banking.poc2.cloud.Poc2AwsCloudService;
import com.banking.poc2.service.PaymentSagaService;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.test.tester.ExecutionGraphQlServiceTester;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:poc2db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.grpc.server.port=0"
})
@AutoConfigureMockMvc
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
    @Autowired private JobOperator jobOperator;
    @Autowired @Qualifier("paymentReconciliationJob") private Job paymentReconciliationJob;
    @Autowired private Poc2AwsCloudService cloudService;
    @Autowired private ReactivePaymentClientAndStreamService reactivePaymentService;
    @Autowired private PaymentFluxRepository paymentFluxRepo;
    @Autowired private PaymentGrpcServiceImpl grpcService;
    @Autowired private ExecutionGraphQlService graphQlService;
    @Autowired private MockMvc mockMvc;

    @Test
    void verifiesIdempotencyConcurrentDebitsLedgerCompensationAndOutboxRecovery() throws InterruptedException {
        walletRepo.save(new WalletAccount("W-SENDER", new BigDecimal("1000.00")));
        walletRepo.save(new WalletAccount("W-RECEIVER", new BigDecimal("100.00")));

        SagaInstance ok = paymentService.executePayment("pay-idem-1", "W-SENDER", "W-RECEIVER", new BigDecimal("100.00"), false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = paymentService.executePayment("pay-idem-1", "W-SENDER", "W-RECEIVER", new BigDecimal("100.00"), false);
        assertEquals(ok.getSagaId(), dup.getSagaId());
        assertEquals(new BigDecimal("900.00"), walletRepo.findById("W-SENDER").orElseThrow().getAvailableBalance());

        SagaInstance compensated = paymentService.executePayment("pay-fail-ledger", "W-SENDER", "W-RECEIVER", new BigDecimal("200.00"), true);
        assertEquals(SagaStatus.COMPENSATED, compensated.getStatus());
        assertEquals(new BigDecimal("900.00"), walletRepo.findById("W-SENDER").orElseThrow().getAvailableBalance());
        assertEquals(new BigDecimal("200.00"), walletRepo.findById("W-RECEIVER").orElseThrow().getAvailableBalance());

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

    @Test
    void verifiesGrpcAndGraphQl() throws Exception {
        walletRepo.save(new WalletAccount("W-GRPC-A", new BigDecimal("500.00")));
        walletRepo.save(new WalletAccount("W-GRPC-B", new BigDecimal("100.00")));

        String serverName = "poc2-inproc-" + UUID.randomUUID();
        Server server = InProcessServerBuilder.forName(serverName).directExecutor().addService(grpcService).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        try {
            var stub = PaymentGrpcServiceGrpc.newBlockingStub(channel);
            GrpcPaymentReply reply = stub.initiatePayment(GrpcPaymentRequest.newBuilder()
                    .setIdempotencyKey("grpc-pay-1")
                    .setSenderAccount("W-GRPC-A")
                    .setReceiverAccount("W-GRPC-B")
                    .setAmount("50.00")
                    .build());
            assertEquals("COMPLETED", reply.getStatus());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        var gqlTester = ExecutionGraphQlServiceTester.builder(graphQlService).build();
        gqlTester.document("mutation { executePayment(idempotencyKey:\"gql-pay-1\", senderAccount:\"W-GRPC-A\", receiverAccount:\"W-GRPC-B\", amount:\"25.00\") { status } }")
                .execute()
                .path("executePayment.status").entity(String.class).isEqualTo("COMPLETED");
        gqlTester.document("query { wallets { accountId availableBalance } }")
                .execute()
                .path("wallets[0].accountId").hasValue();

        StepVerifier.create(paymentFluxRepo.saveAllFlux(Flux.just(
                new PaymentOrder("PAY-FLUX-1", "W-GRPC-A", "W-GRPC-B", new BigDecimal("75.00"))
        ))).expectNextCount(1).verifyComplete();

        StepVerifier.create(reactivePaymentService.executeReactivePaymentPipeline("PAY-FLUX-1", null))
                .assertNext(res -> {
                    assertEquals("POC2-PAYMENT", res.domain());
                    assertTrue(res.monoZipSummary().contains("PAY-FLUX-1"));
                    assertEquals(10, res.reducedScore());
                    assertTrue(res.repositoryFluxCount() >= 1);
                    assertEquals(res.concatSequence(), res.publisherSubscribedItems());
                })
                .verifyComplete();

        Publisher<PaymentOrder> payPub = paymentFluxRepo.findAllFlux();
        assertTrue(ReactiveOperatorsSupport.subscribeWithBackpressure(payPub, 1).size() >= 1);

        StepVerifier.create(reactivePaymentService.indexPaymentToElastic("PAY-FLUX-1", "W-GRPC-A", "SETTLED", null))
                .assertNext(doc -> assertEquals("PAY-FLUX-1", doc.id()))
                .verifyComplete();
        StepVerifier.create(reactivePaymentService.searchPayments("PAY-FLUX-1", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        assertNotNull(reactivePaymentService.circuitBreakerStatus().state());
    }

    @Test
    void verifiesPaginationAndWalletVersionIncrement() throws Exception {
        walletRepo.save(new WalletAccount("W-PAGE-A", new BigDecimal("400.00")));
        walletRepo.save(new WalletAccount("W-PAGE-B", new BigDecimal("100.00")));
        Long initialVer = walletRepo.findById("W-PAGE-A").orElseThrow().getVersion();

        SagaInstance res = paymentService.executePayment("pay-page-1", "W-PAGE-A", "W-PAGE-B", new BigDecimal("50.00"), false);
        assertEquals(SagaStatus.COMPLETED, res.getStatus());
        Long updatedVer = walletRepo.findById("W-PAGE-A").orElseThrow().getVersion();
        assertNotNull(updatedVer);
        assertTrue(updatedVer > (initialVer != null ? initialVer : 0L));

        mockMvc.perform(get("/api/v1/payments/page?page=0&size=5")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.totalElements").isNumber());
    }

    @Test
    void verifiesSpringBatchElasticsearchLambdaAndEc2() throws Exception {
        walletRepo.save(new WalletAccount("W-BATCH-A", new BigDecimal("600.00")));
        walletRepo.save(new WalletAccount("W-BATCH-B", new BigDecimal("100.00")));
        paymentService.executePayment("pay-batch-1", "W-BATCH-A", "W-BATCH-B", new BigDecimal("85.00"), false);

        JobExecution execution = jobOperator.start(
                paymentReconciliationJob,
                new JobParametersBuilder().addLong("run.id", System.nanoTime()).toJobParameters()
        );
        assertEquals(BatchStatus.COMPLETED, execution.getStatus());
        assertTrue(execution.getExecutionContext().getInt("indexedPaymentsCount", 0) >= 1);
        assertNotNull(execution.getExecutionContext().getString("lambdaStatus", null));

        StepVerifier.create(reactivePaymentService.searchPayments("W-BATCH-A", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();

        ExchangeFunction lambdaOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"status\":\"LAMBDA_PROCESSED\",\"functionName\":\"poc2-payment-reconcile-lambda\",\"awsRequestId\":\"aws-req-200\",\"domain\":\"POC2_PAYMENT_RECONCILIATION\",\"batchId\":\"B-200\",\"elasticIndex\":\"poc2-payments\",\"ec2Origin\":\"i-0ec2test\",\"recordsProcessed\":3}")
                .build());
        StepVerifier.create(cloudService.invokePaymentReconciliationLambda("B-200", 3, lambdaOk))
                .assertNext(res -> {
                    assertEquals("LAMBDA_PROCESSED", res.status());
                    assertFalse(res.fallbackUsed());
                    assertEquals(3, res.recordsProcessed());
                }).verifyComplete();

        ExchangeFunction lambdaDown = req -> Mono.error(new RuntimeException("Lambda endpoint offline"));
        StepVerifier.create(cloudService.invokePaymentReconciliationLambda("B-201", 2, lambdaDown))
                .assertNext(res -> {
                    assertEquals("LAMBDA_CB_FALLBACK", res.status());
                    assertTrue(res.fallbackUsed());
                    assertEquals("poc2-payments", res.elasticIndex());
                }).verifyComplete();

        mockMvc.perform(post("/api/v1/payments/batch/reconcile")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobName").value("paymentReconciliationJob"))
                .andExpect(jsonPath("$.batchStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.elasticIndex").value("poc2-payments"));

        mockMvc.perform(get("/api/v1/payments/cloud/status")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("poc2-payment-platform"))
                .andExpect(jsonPath("$.elasticIndex").value("poc2-payments"));
    }
}
