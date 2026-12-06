package com.banking.poc3.graphql;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc3.camel.EnterpriseEipRoutes;
import com.banking.poc3.reactive.ReactivePartnerWebClientService;
import com.banking.poc3.service.IntegrationSagaService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

@Controller
public class IntegrationGraphQlController {

    public record IntegrationHealthGql(String hubName, int dlqCount, int deliveredCount) {}
    public record IntegrationSagaResult(String sagaId, String status) {}
    public record DispatchEventGql(String dispatchId, String partnerCode, String status, String channel, String timestamp) {}

    private final IntegrationSagaService sagaService;
    private final ReactivePartnerWebClientService reactivePartner;

    public IntegrationGraphQlController(
            IntegrationSagaService sagaService,
            ReactivePartnerWebClientService reactivePartner) {
        this.sagaService = sagaService;
        this.reactivePartner = reactivePartner;
    }

    @QueryMapping
    public IntegrationHealthGql integrationStatus() {
        return new IntegrationHealthGql(
                "POC3_INTEGRATION_HUB",
                EnterpriseEipRoutes.DLQ_LOG.size(),
                EnterpriseEipRoutes.DELIVERED_PARTNERS.size()
        );
    }

    @MutationMapping
    public IntegrationSagaResult executeIntegration(
            @Argument String idempotencyKey,
            @Argument String format,
            @Argument String payload) {
        SagaInstance instance = sagaService.executeIntegration(idempotencyKey, format, payload, false);
        return new IntegrationSagaResult(instance.getSagaId(), instance.getStatus().name());
    }

    @SubscriptionMapping
    public Flux<DispatchEventGql> dispatchEvents() {
        return reactivePartner.streamDispatches()
                .map(d -> new DispatchEventGql(
                        d.dispatchId(), d.partnerCode(), d.status(), d.channel(), d.timestamp().toString()));
    }
}
