package com.banking.poc3;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.poc3.camel.EnterpriseEipRoutes;
import com.banking.poc3.grpc.IntegrationGrpcServiceImpl;
import com.banking.poc3.grpc.proto.GrpcDispatchReply;
import com.banking.poc3.grpc.proto.GrpcDispatchRequest;
import com.banking.poc3.grpc.proto.IntegrationGrpcServiceGrpc;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.poc3.domain.IntegrationDomain.IntegrationDispatchRecord;
import com.banking.poc3.reactive.IntegrationFluxRepository;
import com.banking.poc3.reactive.ReactivePartnerWebClientService;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import com.banking.poc3.reactive.ReactivePartnerWebClientService.PartnerDispatchRequest;
import com.banking.poc3.service.IntegrationSagaService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.apache.camel.ProducerTemplate;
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
class Poc3IntegrationTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("partner").build();
        }
    }

    @Autowired private IntegrationSagaService sagaService;
    @Autowired private ProducerTemplate camel;
    @Autowired private ReactivePartnerWebClientService reactivePartner;
    @Autowired private IntegrationFluxRepository integrationFluxRepo;
    @Autowired private IntegrationGrpcServiceImpl grpcService;
    @Autowired private ExecutionGraphQlService graphQlService;

    @Test
    void exercisesAllCamelEipsIntegrationSagaAndDlq() {
        EnterpriseEipRoutes.DLQ_LOG.clear();
        EnterpriseEipRoutes.WIRE_TAP_LOG.clear();
        EnterpriseEipRoutes.DELIVERED_PARTNERS.clear();

        SagaInstance ok = sagaService.executeIntegration("poc3-msg-1", "JSON", "{\"bank\":\"CORE\"}", false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());

        camel.sendBodyAndHeader("direct:partnerInbound", "<malformed>xml", "messageId", "bad-xml-1");
        assertFalse(EnterpriseEipRoutes.DLQ_LOG.isEmpty());

        camel.sendBody("direct:batchPipeline", "TX1,TX2");
        assertTrue(EnterpriseEipRoutes.WIRE_TAP_LOG.contains("FINALLY_DONE"));
        assertTrue(EnterpriseEipRoutes.DELIVERED_PARTNERS.stream().anyMatch(s -> s.contains("TX1@FX=1.08;TX2@FX=1.08")));

        SagaInstance failed = sagaService.executeIntegration("poc3-msg-fail", "XML", "<swift>MT103</swift>", true);
        assertEquals(SagaStatus.COMPENSATED, failed.getStatus());
    }

    @Test
    void verifiesReactiveWebClientPartnerDispatchAndFallback() {
        ExchangeFunction stubPartnerOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"dispatchId\":\"DSP-1\",\"partnerCode\":\"SWIFT\",\"status\":\"ACCEPTED\",\"channel\":\"WEBCLIENT_HTTP\",\"timestamp\":\"2026-12-06T10:00:00Z\"}")
                .build());

        StepVerifier.create(reactivePartner.dispatchReactive(new PartnerDispatchRequest("SWIFT", "XML", "<mt103/>"), stubPartnerOk))
                .assertNext(ack -> assertEquals("ACCEPTED", ack.status()))
                .verifyComplete();

        ExchangeFunction stubPartnerDown = req -> Mono.error(new RuntimeException("Partner 503"));
        StepVerifier.create(reactivePartner.dispatchReactive(new PartnerDispatchRequest("ACH", "JSON", "{}"), stubPartnerDown))
                .assertNext(ack -> assertEquals("QUEUED_DLQ_FALLBACK", ack.status()))
                .verifyComplete();
    }

    @Test
    void verifiesGrpcAndGraphQl() throws Exception {
        String serverName = "poc3-inproc-" + UUID.randomUUID();
        Server server = InProcessServerBuilder.forName(serverName).directExecutor().addService(grpcService).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        try {
            var stub = IntegrationGrpcServiceGrpc.newBlockingStub(channel);
            GrpcDispatchReply reply = stub.dispatchPartnerMessage(GrpcDispatchRequest.newBuilder()
                    .setIdempotencyKey("grpc-poc3-1")
                    .setFormat("JSON")
                    .setPayload("{\"tx\":\"SWIFT-1\"}")
                    .build());
            assertEquals("COMPLETED", reply.getStatus());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        var gqlTester = ExecutionGraphQlServiceTester.builder(graphQlService).build();
        gqlTester.document("mutation($p: String!) { executeIntegration(idempotencyKey:\"gql-poc3-1\", format:\"JSON\", payload:$p) { status } }").variable("p", "{\"tx\":\"1\"}")
                .execute()
                .path("executeIntegration.status").entity(String.class).isEqualTo("COMPLETED");
        gqlTester.document("query { integrationStatus { hubName } }")
                .execute()
                .path("integrationStatus.hubName").entity(String.class).isEqualTo("POC3_INTEGRATION_HUB");

        StepVerifier.create(integrationFluxRepo.saveAllFlux(Flux.just(
                new IntegrationDispatchRecord("DISP-FLUX-1", "FEDWIRE", "JSON", "DISPATCHED")
        ))).expectNextCount(1).verifyComplete();

        StepVerifier.create(reactivePartner.executeReactiveIntegrationPipeline("DISP-FLUX-1", null))
                .assertNext(res -> {
                    assertEquals("POC3-INTEGRATION", res.domain());
                    assertTrue(res.monoZipSummary().contains("DISP-FLUX-1"));
                    assertEquals(10, res.reducedScore());
                    assertTrue(res.repositoryFluxCount() >= 1);
                    assertEquals(res.concatSequence(), res.publisherSubscribedItems());
                })
                .verifyComplete();

        Publisher<IntegrationDispatchRecord> dispPub = integrationFluxRepo.findAllFlux();
        assertTrue(ReactiveOperatorsSupport.subscribeWithBackpressure(dispPub, 1).size() >= 1);

        StepVerifier.create(reactivePartner.indexDispatchToElastic("DISP-FLUX-1", "FEDWIRE", "JSON", null))
                .assertNext(doc -> assertEquals("DISP-FLUX-1", doc.id()))
                .verifyComplete();
        StepVerifier.create(reactivePartner.searchDispatches("FEDWIRE", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        assertNotNull(reactivePartner.circuitBreakerStatus().state());
    }
}
