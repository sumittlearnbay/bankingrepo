package com.banking.poc3.grpc;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc3.grpc.proto.*;
import com.banking.poc3.service.IntegrationSagaService;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

@Service
public class IntegrationGrpcServiceImpl extends IntegrationGrpcServiceGrpc.IntegrationGrpcServiceImplBase {

    private final IntegrationSagaService sagaService;

    public IntegrationGrpcServiceImpl(IntegrationSagaService sagaService) {
        this.sagaService = sagaService;
    }

    @Override
    public void dispatchPartnerMessage(GrpcDispatchRequest req, StreamObserver<GrpcDispatchReply> responseObserver) {
        SagaInstance instance = sagaService.executeIntegration(
                req.getIdempotencyKey(), req.getFormat(), req.getPayload(), false);
        responseObserver.onNext(GrpcDispatchReply.newBuilder()
                .setSagaId(instance.getSagaId())
                .setStatus(instance.getStatus().name())
                .setChannel("GRPC_INTEGRATION_HUB")
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void streamDispatches(GrpcStreamQuery req, StreamObserver<GrpcDispatchReply> responseObserver) {
        responseObserver.onNext(GrpcDispatchReply.newBuilder()
                .setSagaId("STREAM-ACK-" + req.getPartnerCode())
                .setStatus("ACTIVE")
                .setChannel("GRPC_STREAM")
                .build());
        responseObserver.onCompleted();
    }
}
