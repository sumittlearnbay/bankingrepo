package com.banking.poc6.graphql;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc6.domain.ItsmDomain.IncidentRepository;
import com.banking.poc6.reactive.ReactiveItsmNotifierService;
import com.banking.poc6.reactive.ReactiveItsmNotifierService.IncidentStreamEvent;
import com.banking.poc6.service.IncidentAutomationSagaService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

import java.util.List;

@Controller
public class ItsmGraphQlController {

    public record IncidentGql(String incidentId, String severity, String status, String assignedTeam, String serviceNowSysId) {}
    public record ItsmSagaResult(String sagaId, String status) {}

    private final IncidentRepository incidentRepo;
    private final IncidentAutomationSagaService sagaService;
    private final ReactiveItsmNotifierService reactiveNotifier;

    public ItsmGraphQlController(
            IncidentRepository incidentRepo,
            IncidentAutomationSagaService sagaService,
            ReactiveItsmNotifierService reactiveNotifier) {
        this.incidentRepo = incidentRepo;
        this.sagaService = sagaService;
        this.reactiveNotifier = reactiveNotifier;
    }

    @QueryMapping
    public List<IncidentGql> incidents() {
        return incidentRepo.findAll().stream()
                .map(i -> new IncidentGql(i.getIncidentId(), i.getSeverity().name(), i.getStatus().name(),
                        i.getAssignedTeam(), i.getServiceNowSysId()))
                .toList();
    }

    @QueryMapping
    public IncidentGql incidentById(@Argument String incidentId) {
        return incidentRepo.findById(incidentId)
                .map(i -> new IncidentGql(i.getIncidentId(), i.getSeverity().name(), i.getStatus().name(),
                        i.getAssignedTeam(), i.getServiceNowSysId()))
                .orElse(null);
    }

    @MutationMapping
    public ItsmSagaResult handleAlert(
            @Argument String alertFingerprint,
            @Argument String signalType,
            @Argument boolean failVerification) {
        SagaInstance instance = sagaService.handleAlert(alertFingerprint, signalType, failVerification);
        reactiveNotifier.emitIncidentEvent(instance.getSagaId(), signalType, instance.getStatus().name());
        return new ItsmSagaResult(instance.getSagaId(), instance.getStatus().name());
    }

    @SubscriptionMapping
    public Flux<IncidentStreamEvent> incidentEvents() {
        return reactiveNotifier.streamIncidentEvents();
    }
}
