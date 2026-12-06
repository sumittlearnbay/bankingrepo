package com.banking.poc3;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.poc3.camel.EnterpriseEipRoutes;
import com.banking.poc3.reactive.ReactivePartnerWebClientService;
import com.banking.poc3.reactive.ReactivePartnerWebClientService.PartnerDispatchRequest;
import com.banking.poc3.service.IntegrationSagaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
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

    @Test
    void exercisesAllCamelEipsIntegrationSagaAndDlq() {
        EnterpriseEipRoutes.DLQ_LOG.clear();
        EnterpriseEipRoutes.WIRE_TAP_LOG.clear();
        EnterpriseEipRoutes.DELIVERED_PARTNERS.clear();

        // 1. JSON transformation + Saga COMPLETED
        SagaInstance ok = sagaService.executeIntegration("poc3-msg-1", "JSON", "{\"bank\":\"CORE\"}", false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());

        // 2. Malformed XML routed to onException DLQ
        camel.sendBodyAndHeader("direct:partnerInbound", "<malformed>xml", "messageId", "bad-xml-1");
        assertFalse(EnterpriseEipRoutes.DLQ_LOG.isEmpty());

        // 3. Batch EIP pipeline (split, aggregate, enrich, multicast, recipientList, routingSlip, dynamicRouter, doTry/doFinally)
        camel.sendBody("direct:batchPipeline", "TX1,TX2");
        assertTrue(EnterpriseEipRoutes.WIRE_TAP_LOG.contains("FINALLY_DONE"));
        assertTrue(EnterpriseEipRoutes.DELIVERED_PARTNERS.stream().anyMatch(s -> s.contains("TX1@FX=1.08;TX2@FX=1.08")));

        // 4. External partner 503 -> Saga compensation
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
}
