package com.banking.poc4.graphql;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc4.domain.SettlementDomain.SettlementRepo;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService.SettlementStreamEvent;
import com.banking.poc4.service.SettlementSagaService;
import com.banking.poc4.service.SettlementSagaService.ReconciliationReport;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;

@Controller
public class SettlementGraphQlController {

    public record SettlementGql(String settlementId, String amount, String state) {}
    public record ReconciliationGql(String totalSettled, String totalLedger, boolean balanced) {}
    public record SettlementSagaResult(String sagaId, String status) {}

    private final SettlementRepo settlementRepo;
    private final SettlementSagaService settlementService;
    private final ReactiveSettlementNotifierService reactiveNotifier;

    public SettlementGraphQlController(
            SettlementRepo settlementRepo,
            SettlementSagaService settlementService,
            ReactiveSettlementNotifierService reactiveNotifier) {
        this.settlementRepo = settlementRepo;
        this.settlementService = settlementService;
        this.reactiveNotifier = reactiveNotifier;
    }

    @QueryMapping
    public List<SettlementGql> settlements() {
        return settlementRepo.findAll().stream()
                .map(s -> new SettlementGql(s.getSettlementId(), s.getAmount().toPlainString(), s.getState().name()))
                .toList();
    }

    @QueryMapping
    public ReconciliationGql reconciliationReport() {
        ReconciliationReport r = settlementService.runFinancialReconciliation();
        return new ReconciliationGql(r.totalSettled().toPlainString(), r.totalLedger().toPlainString(), r.balanced());
    }

    @MutationMapping
    public SettlementSagaResult settleBatch(
            @Argument String idempotencyKey,
            @Argument String settlementId,
            @Argument String amount) {
        BigDecimal amt = new BigDecimal(amount);
        SagaInstance instance = settlementService.settle(idempotencyKey, settlementId, amt, false);
        reactiveNotifier.emitSettlementEvent(settlementId, amt.toPlainString(), instance.getStatus().name());
        return new SettlementSagaResult(instance.getSagaId(), instance.getStatus().name());
    }

    @SubscriptionMapping
    public Flux<SettlementStreamEvent> settlementEvents() {
        return reactiveNotifier.streamSettlementEvents();
    }
}
