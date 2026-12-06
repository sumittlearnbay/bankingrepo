package com.banking.poc6.camel;

import com.banking.platform.messaging.camel.BaseEnterpriseRouteBuilder;
import org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class ServiceNowIntegrationRoutes extends BaseEnterpriseRouteBuilder {

    @Override
    public void configure() {
        configureStandardDlq("log:poc6-itsm-dlq?level=ERROR");

        from("direct:createServiceNowIncident")
                .routeId("poc6-servicenow-route")
                .idempotentConsumer(header("alertFingerprint"), MemoryIdempotentRepository.memoryIdempotentRepository(500))
                .process(exchange -> {
                    String snId = "SN-INC-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
                    exchange.getIn().setBody(snId);
                });
    }
}
