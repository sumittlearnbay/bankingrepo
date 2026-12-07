package com.banking.poc5;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.poc5.grpc.FraudGrpcServiceImpl;
import com.banking.poc5.grpc.proto.FraudGrpcServiceGrpc;
import com.banking.poc5.grpc.proto.GrpcFraudReply;
import com.banking.poc5.grpc.proto.GrpcFraudRequest;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.poc5.domain.FraudDomain.FraudCaseRecord;
import com.banking.poc5.reactive.FraudFluxRepository;
import com.banking.poc5.reactive.ReactiveFraudBridgeService;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import com.banking.poc5.service.FraudReviewSagaService;
import com.banking.poc5.streams.FraudStreamsTopology;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.*;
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
import java.time.Instant;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"spring.grpc.server.port=0"})
class Poc5FraudTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("analyst").build();
        }
    }

    @Autowired private FraudReviewSagaService fraudSagaService;
    @Autowired private FraudGrpcServiceImpl grpcService;
    @Autowired private ExecutionGraphQlService graphQlService;
    @Autowired private ReactiveFraudBridgeService reactiveBridge;
    @Autowired private FraudFluxRepository fraudFluxRepo;

    @Test
    void verifiesKafkaStreamsTumblingWindowOutOfOrderAndGracePeriod() {
        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "poc5-fraud-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");

        try (TopologyTestDriver driver = new TopologyTestDriver(FraudStreamsTopology.buildTopology(), props)) {
            TestInputTopic<String, String> riskIn = driver.createInputTopic(
                    FraudStreamsTopology.RISK_PROFILE_KTABLE_TOPIC, Serdes.String().serializer(), Serdes.String().serializer());
            TestInputTopic<String, String> txIn = driver.createInputTopic(
                    FraudStreamsTopology.TX_INPUT_TOPIC, Serdes.String().serializer(), Serdes.String().serializer());
            TestOutputTopic<String, String> alertsOut = driver.createOutputTopic(
                    FraudStreamsTopology.FRAUD_ALERTS_OUT_TOPIC, Serdes.String().deserializer(), Serdes.String().deserializer());

            Instant baseTime = Instant.parse("2026-12-06T10:00:00Z");
            riskIn.pipeInput("ACC-99", "HIGH", baseTime);

            txIn.pipeInput("ACC-99", "TX-1", baseTime.plusSeconds(5));
            txIn.pipeInput("ACC-99", "TX-2", baseTime.plusSeconds(20));
            txIn.pipeInput("ACC-99", "TX-3-LATE-IN-WINDOW", baseTime.plusSeconds(10));

            var records = alertsOut.readKeyValuesToList();
            assertFalse(records.isEmpty());
            assertEquals("ACC-99", records.getLast().key);
            assertTrue(records.getLast().value.contains("HIGH_VELOCITY_ALERT:count=3"));
        }
    }

    @Test
    void verifiesFraudReviewSagaAndCompensation() {
        var attrsOk = new ConcurrentHashMap<String, Object>();
        SagaInstance confirmed = fraudSagaService.reviewTransaction("fraud-1", "ACC-99", false, attrsOk);
        assertEquals(SagaStatus.COMPLETED, confirmed.getStatus());
        assertEquals(90, attrsOk.get("riskScore"));

        var attrsComp = new ConcurrentHashMap<String, Object>();
        SagaInstance released = fraudSagaService.reviewTransaction("fraud-2", "ACC-99", true, attrsComp);
        assertEquals(SagaStatus.COMPENSATED, released.getStatus());
        assertEquals(false, attrsComp.get("accountHeld"));
    }

    @Test
    void verifiesGrpcGraphQlAndWebFluxWebClient() throws Exception {
        String serverName = "poc5-inproc-" + UUID.randomUUID();
        Server server = InProcessServerBuilder.forName(serverName).directExecutor().addService(grpcService).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        try {
            var stub = FraudGrpcServiceGrpc.newBlockingStub(channel);
            GrpcFraudReply reply = stub.evaluateFraud(GrpcFraudRequest.newBuilder()
                    .setIdempotencyKey("grpc-poc5-1")
                    .setAccountId("ACC-GRPC-1")
                    .setAmount("12000")
                    .build());
            assertEquals("COMPLETED", reply.getStatus());
            assertEquals(90, reply.getRiskScore());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        var gqlTester = ExecutionGraphQlServiceTester.builder(graphQlService).build();
        gqlTester.document("mutation { reviewTransaction(idempotencyKey:\"gql-poc5-1\", accountId:\"ACC-GQL-1\", analystRejected:false) { status riskScore } }")
                .execute()
                .path("reviewTransaction.status").entity(String.class).isEqualTo("COMPLETED");
        gqlTester.document("query { fraudStatus(accountId:\"ACC-GQL-1\") { engine } }")
                .execute()
                .path("fraudStatus.engine").entity(String.class).isEqualTo("KAFKA_STREAMS_AND_WEBFLUX");

        ExchangeFunction stubOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"accountId\":\"ACC-RX\",\"riskScore\":88,\"decision\":\"HOLD_HIGH_RISK\"}")
                .build());
        StepVerifier.create(reactiveBridge.scoreWithReactiveEngineWebClient("ACC-RX", new BigDecimal("14000"), stubOk))
                .assertNext(res -> assertEquals("HOLD_HIGH_RISK", res.decision()))
                .verifyComplete();

        ExchangeFunction stubDown = req -> Mono.error(new RuntimeException("Reactive engine offline"));
        StepVerifier.create(reactiveBridge.scoreWithReactiveEngineWebClient("ACC-RX-LOW", new BigDecimal("100"), stubDown))
                .assertNext(res -> assertEquals("ALLOW", res.decision()))
                .verifyComplete();

        StepVerifier.create(fraudFluxRepo.saveAllFlux(Flux.just(
                new FraudCaseRecord("CASE-FLUX-1", "ACC-F1", 82, "HOLD_HIGH_RISK")
        ))).expectNextCount(1).verifyComplete();

        StepVerifier.create(reactiveBridge.executeReactiveFraudPipeline("CASE-FLUX-1", null))
                .assertNext(res -> {
                    assertEquals("POC5-FRAUD", res.domain());
                    assertTrue(res.monoZipSummary().contains("CASE-FLUX-1"));
                    assertEquals(10, res.reducedScore());
                    assertTrue(res.repositoryFluxCount() >= 1);
                    assertEquals(res.concatSequence(), res.publisherSubscribedItems());
                })
                .verifyComplete();

        Publisher<FraudCaseRecord> fraudPub = fraudFluxRepo.findAllFlux();
        assertTrue(ReactiveOperatorsSupport.subscribeWithBackpressure(fraudPub, 1).size() >= 1);

        StepVerifier.create(reactiveBridge.indexFraudCaseToElastic("CASE-FLUX-1", "ACC-F1", 82, "HOLD_HIGH_RISK", null))
                .assertNext(doc -> assertEquals("CASE-FLUX-1", doc.id()))
                .verifyComplete();
        StepVerifier.create(reactiveBridge.searchFraudCases("HOLD_HIGH_RISK", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        assertNotNull(reactiveBridge.circuitBreakerStatus().state());
    }
}
