package com.banking.poc4;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.platform.saga.SagaRepositories.SagaStateRepository;
import com.banking.poc4.domain.SettlementDomain.*;
import com.banking.poc4.grpc.SettlementGrpcServiceImpl;
import com.banking.poc4.grpc.proto.*;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService;
import com.banking.poc4.reactive.SettlementFluxRepository;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import com.banking.poc4.cloud.Poc4AwsCloudService;
import com.banking.poc4.service.SettlementSagaService;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import com.banking.poc4.xa.TwoPhaseCommitCoordinator;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.test.tester.ExecutionGraphQlServiceTester;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"spring.grpc.server.port=0"})
@AutoConfigureMockMvc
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
    @Autowired private SettlementGrpcServiceImpl grpcService;
    @Autowired private ExecutionGraphQlService graphQlService;
    @Autowired private ReactiveSettlementNotifierService reactiveNotifier;
    @Autowired private SettlementFluxRepository settlementFluxRepo;
    @Autowired private JobOperator jobOperator;
    @Autowired @Qualifier("settlementClearingJob") private Job settlementClearingJob;
    @Autowired private Poc4AwsCloudService cloudService;
    @Autowired private MockMvc mockMvc;

    @Test
    void verifiesXaTwoPhaseCommitRollbackAndCommitPlusSagaOutboxAndReconciliation() throws Exception {
        xaCoordinator.executeXaTwoPhaseCommit("XA-OK-1", new BigDecimal("5000.00"), false);
        assertTrue(xaCoordinator.existsInSettlementXa("XA-OK-1"));
        assertTrue(xaCoordinator.existsInLedgerXa("XA-OK-1"));

        assertThrows(IllegalStateException.class,
                () -> xaCoordinator.executeXaTwoPhaseCommit("XA-FAIL-1", new BigDecimal("9999.00"), true));
        assertFalse(xaCoordinator.existsInSettlementXa("XA-FAIL-1"));
        assertFalse(xaCoordinator.existsInLedgerXa("XA-FAIL-1"));

        SagaInstance ok = settlementService.settle("settle-idem-1", "SET-1", new BigDecimal("1200.00"), false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = settlementService.settle("settle-idem-1", "SET-1", new BigDecimal("1200.00"), false);
        assertEquals(ok.getSagaId(), dup.getSagaId());
        assertFalse(outboxRepo.findByPublishedFalse().isEmpty());

        SagaInstance comp = settlementService.settle("settle-idem-fail", "SET-2", new BigDecimal("800.00"), true);
        assertEquals(SagaStatus.COMPENSATED, comp.getStatus());
        assertEquals(SettlementState.COMPENSATED, settlementRepo.findById("SET-2").orElseThrow().getState());
        assertFalse(ledgerRepo.existsById("SET-2"));

        var report = settlementService.runFinancialReconciliation();
        assertTrue(report.balanced());
        assertTrue(report.totalSettled().compareTo(new BigDecimal("1200.00")) >= 0);
        assertEquals(3, settlementService.architectureComparison().size());

        SagaInstance crashed = SagaInstance.startNew(SettlementSagaService.SAGA_TYPE, "settle-crash-1", "SET-1");
        crashed.setStatus(SagaStatus.IN_PROGRESS);
        crashed.setCurrentStepIndex(3);
        sagaRepo.save(crashed);
        assertEquals(1, orchestrator.recoverInterruptedSagas(Map.of("failReconcile", false)));
        assertEquals(SagaStatus.COMPLETED, sagaRepo.findById(crashed.getSagaId()).orElseThrow().getStatus());
    }

    @Test
    void verifiesGrpcGraphQlAndWebFluxWebClient() throws Exception {
        String serverName = "poc4-inproc-" + UUID.randomUUID();
        Server server = InProcessServerBuilder.forName(serverName).directExecutor().addService(grpcService).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        try {
            var stub = SettlementGrpcServiceGrpc.newBlockingStub(channel);
            GrpcSettlementReply reply = stub.executeSettlement(GrpcSettlementRequest.newBuilder()
                    .setIdempotencyKey("grpc-poc4-1")
                    .setSettlementId("SET-GRPC-1")
                    .setAmount("300.00")
                    .build());
            assertEquals("COMPLETED", reply.getStatus());
            assertTrue(stub.getReconciliation(GrpcReconcileRequest.newBuilder().setScope("ALL").build()).getBalanced());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        var gqlTester = ExecutionGraphQlServiceTester.builder(graphQlService).build();
        gqlTester.document("mutation { settleBatch(idempotencyKey:\"gql-poc4-1\", settlementId:\"SET-GQL-1\", amount:\"450.00\") { status } }")
                .execute()
                .path("settleBatch.status").entity(String.class).isEqualTo("COMPLETED");
        gqlTester.document("query { reconciliationReport { balanced } }")
                .execute()
                .path("reconciliationReport.balanced").entity(Boolean.class).isEqualTo(true);

        ExchangeFunction stubOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"settlementId\":\"SET-RX-1\",\"status\":\"CLEARED\",\"clearingChannel\":\"FEDWIRE_WEBCLIENT\"}")
                .build());
        StepVerifier.create(reactiveNotifier.notifyClearingHouseWithWebClient("SET-RX-1", new BigDecimal("700"), stubOk))
                .assertNext(ack -> assertEquals("CLEARED", ack.status()))
                .verifyComplete();

        ExchangeFunction stubDown = req -> Mono.error(new RuntimeException("Clearing offline"));
        StepVerifier.create(reactiveNotifier.notifyClearingHouseWithWebClient("SET-RX-2", new BigDecimal("900"), stubDown))
                .assertNext(ack -> assertEquals("QUEUED_RECONCILIATION", ack.status()))
                .verifyComplete();

        StepVerifier.create(settlementFluxRepo.saveAllFlux(Flux.just(
                new SettlementRecord("SET-FLUX-1", new BigDecimal("600.00"), SettlementState.RESERVED)
        ))).expectNextCount(1).verifyComplete();

        StepVerifier.create(reactiveNotifier.executeReactiveSettlementPipeline("SET-FLUX-1", null))
                .assertNext(res -> {
                    assertEquals("POC4-SETTLEMENT", res.domain());
                    assertTrue(res.monoZipSummary().contains("SET-FLUX-1"));
                    assertEquals(10, res.reducedScore());
                    assertTrue(res.repositoryFluxCount() >= 1);
                    assertEquals(res.concatSequence(), res.publisherSubscribedItems());
                })
                .verifyComplete();

        Publisher<SettlementRecord> setPub = settlementFluxRepo.findAllFlux();
        assertTrue(ReactiveOperatorsSupport.subscribeWithBackpressure(setPub, 1).size() >= 1);
        StepVerifier.create(settlementFluxRepo.deleteByIdMono("SET-FLUX-1")).verifyComplete();

        StepVerifier.create(reactiveNotifier.indexSettlementToElastic("SET-FLUX-1", new BigDecimal("600.00"), "SETTLED", null))
                .assertNext(doc -> assertEquals("SET-FLUX-1", doc.id()))
                .verifyComplete();
        StepVerifier.create(reactiveNotifier.searchSettlements("SET-FLUX-1", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        assertNotNull(reactiveNotifier.circuitBreakerStatus().state());
    }

    @Test
    void verifiesSpringBatchElasticsearchLambdaAndEc2() throws Exception {
        settlementService.settle("settle-batch-1", "SET-BATCH-1", new BigDecimal("1500.00"), false);

        JobExecution execution = jobOperator.start(
                settlementClearingJob,
                new JobParametersBuilder().addLong("run.id", System.nanoTime()).toJobParameters()
        );
        assertEquals(BatchStatus.COMPLETED, execution.getStatus());
        assertTrue(execution.getExecutionContext().getInt("indexedSettlementsCount", 0) >= 1);
        assertNotNull(execution.getExecutionContext().getString("lambdaStatus", null));

        StepVerifier.create(reactiveNotifier.searchSettlements("SET-BATCH-1", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();

        ExchangeFunction lambdaOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"status\":\"LAMBDA_PROCESSED\",\"functionName\":\"poc4-settlement-clearing-lambda\",\"awsRequestId\":\"aws-req-400\",\"domain\":\"POC4_SETTLEMENT_CLEARING\",\"batchId\":\"B-400\",\"elasticIndex\":\"poc4-settlements\",\"ec2Origin\":\"i-0ec2test\",\"recordsProcessed\":4}")
                .build());
        StepVerifier.create(cloudService.invokeSettlementClearingLambda("B-400", 4, lambdaOk))
                .assertNext(res -> {
                    assertEquals("LAMBDA_PROCESSED", res.status());
                    assertFalse(res.fallbackUsed());
                    assertEquals(4, res.recordsProcessed());
                }).verifyComplete();

        ExchangeFunction lambdaDown = req -> Mono.error(new RuntimeException("Lambda endpoint offline"));
        StepVerifier.create(cloudService.invokeSettlementClearingLambda("B-401", 2, lambdaDown))
                .assertNext(res -> {
                    assertEquals("LAMBDA_CB_FALLBACK", res.status());
                    assertTrue(res.fallbackUsed());
                    assertEquals("poc4-settlements", res.elasticIndex());
                }).verifyComplete();

        mockMvc.perform(post("/api/v1/settlements/batch/clearing")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jobName").value("settlementClearingJob"))
                .andExpect(jsonPath("$.batchStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.elasticIndex").value("poc4-settlements"));

        mockMvc.perform(get("/api/v1/settlements/cloud/status")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("poc4-settlement-platform"))
                .andExpect(jsonPath("$.elasticIndex").value("poc4-settlements"));
    }
}
