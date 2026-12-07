package com.banking.poc6;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.platform.saga.SagaRepositories.SagaAuditRepository;
import com.banking.poc6.domain.ItsmDomain.*;
import com.banking.poc6.grpc.ItsmGrpcServiceImpl;
import com.banking.poc6.grpc.proto.GrpcAlertRequest;
import com.banking.poc6.grpc.proto.GrpcIncidentReply;
import com.banking.poc6.grpc.proto.ItsmGrpcServiceGrpc;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.poc6.reactive.IncidentFluxRepository;
import com.banking.poc6.reactive.ReactiveItsmNotifierService;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import com.banking.poc6.service.IncidentAutomationSagaService;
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

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"spring.grpc.server.port=0"})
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
    @Autowired private ItsmGrpcServiceImpl grpcService;
    @Autowired private ExecutionGraphQlService graphQlService;
    @Autowired private ReactiveItsmNotifierService reactiveNotifier;
    @Autowired private IncidentFluxRepository incidentFluxRepo;

    @Test
    void verifiesHttp500DbPoolP1P2DeduplicationAndRecoveryAudit() {
        long before = incidentRepo.count();
        SagaInstance p1 = itsmService.handleAlert("fp-http500-poc2", "HTTP_500_STORM", false);
        assertEquals(SagaStatus.COMPLETED, p1.getStatus());
        SagaInstance dup = itsmService.handleAlert("fp-http500-poc2", "HTTP_500_STORM", false);
        assertEquals(p1.getSagaId(), dup.getSagaId());
        assertEquals(before + 1, incidentRepo.count());
        assertTrue(incidentRepo.findAll().stream().anyMatch(i -> i.getSeverity() == Severity.P1_CRITICAL));

        SagaInstance p2 = itsmService.handleAlert("fp-lat-poc3", "LATENCY_SPIKE", false);
        assertEquals(SagaStatus.COMPLETED, p2.getStatus());
        assertTrue(incidentRepo.findAll().stream().anyMatch(i -> i.getSeverity() == Severity.P2_HIGH));

        SagaInstance failed = itsmService.handleAlert("fp-dbpool-poc4", "DB_POOL_EXHAUSTION", true);
        assertEquals(SagaStatus.COMPENSATED, failed.getStatus());
        assertTrue(incidentRepo.findAll().stream().anyMatch(i -> i.getStatus() == IncidentStatus.ESCALATED_MANUAL));
        assertFalse(auditRepo.findBySagaIdOrderByIdAsc(failed.getSagaId()).isEmpty());
    }

    @Test
    void verifiesGrpcGraphQlAndWebFluxWebClient() throws Exception {
        String serverName = "poc6-inproc-" + UUID.randomUUID();
        Server server = InProcessServerBuilder.forName(serverName).directExecutor().addService(grpcService).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        try {
            var stub = ItsmGrpcServiceGrpc.newBlockingStub(channel);
            GrpcIncidentReply reply = stub.triggerIncident(GrpcAlertRequest.newBuilder()
                    .setAlertFingerprint("grpc-fp-1")
                    .setSignalType("HTTP_500_STORM")
                    .setFailVerification(false)
                    .build());
            assertEquals("COMPLETED", reply.getStatus());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        var gqlTester = ExecutionGraphQlServiceTester.builder(graphQlService).build();
        gqlTester.document("mutation { handleAlert(alertFingerprint:\"gql-fp-1\", signalType:\"LATENCY_SPIKE\", failVerification:false) { status } }")
                .execute()
                .path("handleAlert.status").entity(String.class).isEqualTo("COMPLETED");
        gqlTester.document("query { incidents { incidentId severity } }")
                .execute()
                .path("incidents[0].severity").hasValue();

        ExchangeFunction stubOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"incidentId\":\"INC-1\",\"deliveryStatus\":\"PAGED\",\"channel\":\"PAGERDUTY_WEBCLIENT\"}")
                .build());
        StepVerifier.create(reactiveNotifier.notifyPagerDutyWithWebClient("INC-1", "P1_CRITICAL", stubOk))
                .assertNext(ack -> assertEquals("PAGED", ack.deliveryStatus()))
                .verifyComplete();

        ExchangeFunction stubDown = req -> Mono.error(new RuntimeException("PagerDuty 503"));
        StepVerifier.create(reactiveNotifier.notifyPagerDutyWithWebClient("INC-2", "P1_CRITICAL", stubDown))
                .assertNext(ack -> assertEquals("ESCALATED_FALLBACK", ack.deliveryStatus()))
                .verifyComplete();

        StepVerifier.create(incidentFluxRepo.saveAllFlux(Flux.just(
                new IncidentTicket("INC-FLUX-1", "FP-FLUX-1", "CPU_SPIKE", Severity.P1_CRITICAL)
        ))).expectNextCount(1).verifyComplete();

        StepVerifier.create(reactiveNotifier.executeReactiveItsmPipeline("INC-FLUX-1", null))
                .assertNext(res -> {
                    assertEquals("POC6-ITSM", res.domain());
                    assertTrue(res.monoZipSummary().contains("INC-FLUX-1"));
                    assertEquals(10, res.reducedScore());
                    assertTrue(res.repositoryFluxCount() >= 1);
                    assertEquals(res.concatSequence(), res.publisherSubscribedItems());
                })
                .verifyComplete();

        Publisher<IncidentTicket> incPub = incidentFluxRepo.findAllFlux();
        assertTrue(ReactiveOperatorsSupport.subscribeWithBackpressure(incPub, 1).size() >= 1);

        StepVerifier.create(reactiveNotifier.indexIncidentToElastic("INC-FLUX-1", "P1_CRITICAL", "OPEN", null))
                .assertNext(doc -> assertEquals("INC-FLUX-1", doc.id()))
                .verifyComplete();
        StepVerifier.create(reactiveNotifier.searchIncidents("P1_CRITICAL", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        assertNotNull(reactiveNotifier.circuitBreakerStatus().state());
    }
}
