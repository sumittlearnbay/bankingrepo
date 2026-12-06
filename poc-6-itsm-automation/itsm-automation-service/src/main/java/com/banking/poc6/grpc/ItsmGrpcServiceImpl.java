package com.banking.poc6.grpc;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc6.domain.ItsmDomain.IncidentRepository;
import com.banking.poc6.grpc.proto.*;
import com.banking.poc6.reactive.ReactiveItsmNotifierService;
import com.banking.poc6.service.IncidentAutomationSagaService;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

@Service
public class ItsmGrpcServiceImpl extends ItsmGrpcServiceGrpc.ItsmGrpcServiceImplBase {

    private final IncidentAutomationSagaService sagaService;
    private final IncidentRepository incidentRepo;
    private final ReactiveItsmNotifierService reactiveNotifier;

    public ItsmGrpcServiceImpl(
            IncidentAutomationSagaService sagaService,
            IncidentRepository incidentRepo,
            ReactiveItsmNotifierService reactiveNotifier) {
        this.sagaService = sagaService;
        this.incidentRepo = incidentRepo;
        this.reactiveNotifier = reactiveNotifier;
    }

    @Override
    public void triggerIncident(GrpcAlertRequest req, StreamObserver<GrpcIncidentReply> responseObserver) {
        SagaInstance instance = sagaService.handleAlert(
                req.getAlertFingerprint(), req.getSignalType(), req.getFailVerification());
        reactiveNotifier.emitIncidentEvent(instance.getSagaId(), req.getSignalType(), instance.getStatus().name());
        responseObserver.onNext(GrpcIncidentReply.newBuilder()
                .setSagaId(instance.getSagaId())
                .setStatus(instance.getStatus().name())
                .setSignalType(req.getSignalType())
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void streamIncidents(GrpcIncidentQuery req, StreamObserver<GrpcIncidentUpdate> responseObserver) {
        incidentRepo.findAll().stream()
                .filter(i -> req.getSeverity().isBlank() || i.getSeverity().name().equalsIgnoreCase(req.getSeverity()))
                .forEach(i -> responseObserver.onNext(GrpcIncidentUpdate.newBuilder()
                        .setIncidentId(i.getIncidentId())
                        .setSeverity(i.getSeverity().name())
                        .setStatus(i.getStatus().name())
                        .build()));
        responseObserver.onCompleted();
    }
}
