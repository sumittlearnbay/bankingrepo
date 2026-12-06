package com.banking.poc5.graphql;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc5.reactive.ReactiveFraudBridgeService;
import com.banking.poc5.reactive.ReactiveFraudBridgeService.FraudStreamEvent;
import com.banking.poc5.service.FraudReviewSagaService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

import java.util.concurrent.ConcurrentHashMap;

@Controller
public class FraudGraphQlController {

    public record FraudRiskGql(String accountId, String engine, String status) {}
    public record FraudSagaResult(String sagaId, String status, int riskScore) {}

    private final FraudReviewSagaService sagaService;
    private final ReactiveFraudBridgeService reactiveBridge;

    public FraudGraphQlController(FraudReviewSagaService sagaService, ReactiveFraudBridgeService reactiveBridge) {
        this.sagaService = sagaService;
        this.reactiveBridge = reactiveBridge;
    }

    @QueryMapping
    public FraudRiskGql fraudStatus(@Argument String accountId) {
        return new FraudRiskGql(accountId, "KAFKA_STREAMS_AND_WEBFLUX", "MONITORING");
    }

    @MutationMapping
    public FraudSagaResult reviewTransaction(
            @Argument String idempotencyKey,
            @Argument String accountId,
            @Argument boolean analystRejected) {
        var attrs = new ConcurrentHashMap<String, Object>();
        SagaInstance instance = sagaService.reviewTransaction(idempotencyKey, accountId, analystRejected, attrs);
        int score = (int) attrs.getOrDefault("riskScore", 90);
        reactiveBridge.emitFraudEvent(instance.getSagaId(), accountId, score, instance.getStatus().name());
        return new FraudSagaResult(instance.getSagaId(), instance.getStatus().name(), score);
    }

    @SubscriptionMapping
    public Flux<FraudStreamEvent> fraudAlertEvents() {
        return reactiveBridge.streamFraudEvents();
    }
}
