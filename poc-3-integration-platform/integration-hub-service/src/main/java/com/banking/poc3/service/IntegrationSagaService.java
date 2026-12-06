package com.banking.poc3.service;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaOrchestrator;
import jakarta.annotation.PostConstruct;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class IntegrationSagaService {

    public static final String SAGA_TYPE = "POC3_PARTNER_INTEGRATION";
    private final SagaOrchestrator orchestrator;
    private final ProducerTemplate camel;

    public IntegrationSagaService(SagaOrchestrator orchestrator, ProducerTemplate camel) {
        this.orchestrator = orchestrator;
        this.camel = camel;
    }

    @PostConstruct
    void init() {
        orchestrator.registerDefinition(new SagaDefinition(
                SAGA_TYPE,
                List.of(
                        new SagaStep("RECEIVE", ctx -> StepResult.ok("RECEIVED"), null),
                        new SagaStep("TRANSFORM", ctx -> {
                            String out = camel.requestBodyAndHeaders(
                                    "direct:partnerInbound",
                                    ctx.attributes().get("payload"),
                                    Map.of(
                                            "messageId", ctx.correlationId(),
                                            "channel", "PARTNER",
                                            "format", ctx.attributes().get("format"),
                                            "targetRoute", "partnerTarget"
                                    ),
                                    String.class);
                            ctx.attributes().put("transformed", out);
                            return StepResult.ok("TRANSFORMED");
                        }, null),
                        new SagaStep("VALIDATE", ctx -> {
                            String t = String.valueOf(ctx.attributes().get("transformed"));
                            return t.contains("Malformed") ? StepResult.terminalFailure("Bad XML") : StepResult.ok("VALID");
                        }, null),
                        new SagaStep("ROUTE", ctx -> StepResult.ok("ROUTED"), null),
                        new SagaStep("DELIVER", ctx -> {
                            if (Boolean.TRUE.equals(ctx.attributes().get("failDelivery"))) {
                                return StepResult.terminalFailure("External Bank 503");
                            }
                            return StepResult.ok("DELIVERED");
                        }, ctx -> ctx.attributes().put("reconcileFlag", "MANUAL_RECONCILE")),
                        new SagaStep("CONFIRM", ctx -> StepResult.ok("CONFIRMED"), null)
                ),
                RetryPolicy.defaultPolicy()
        ));
    }

    public SagaInstance executeIntegration(String idempotencyKey, String format, String payload, boolean failDelivery) {
        Map<String, Object> attrs = new ConcurrentHashMap<>();
        attrs.put("format", format);
        attrs.put("payload", payload);
        attrs.put("failDelivery", failDelivery);
        return orchestrator.startOrGet(SAGA_TYPE, idempotencyKey, payload, attrs);
    }
}
