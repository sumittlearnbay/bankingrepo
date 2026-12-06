package com.banking.poc5.grpc;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc5.grpc.proto.*;
import com.banking.poc5.reactive.ReactiveFraudBridgeService;
import com.banking.poc5.service.FraudReviewSagaService;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

import java.util.concurrent.ConcurrentHashMap;

@Service
public class FraudGrpcServiceImpl extends FraudGrpcServiceGrpc.FraudGrpcServiceImplBase {

    private final FraudReviewSagaService sagaService;
    private final ReactiveFraudBridgeService reactiveBridge;

    public FraudGrpcServiceImpl(FraudReviewSagaService sagaService, ReactiveFraudBridgeService reactiveBridge) {
        this.sagaService = sagaService;
        this.reactiveBridge = reactiveBridge;
    }

    @Override
    public void evaluateFraud(GrpcFraudRequest req, StreamObserver<GrpcFraudReply> responseObserver) {
        var attrs = new ConcurrentHashMap<String, Object>();
        SagaInstance instance = sagaService.reviewTransaction(req.getIdempotencyKey(), req.getAccountId(), false, attrs);
        int score = (int) attrs.getOrDefault("riskScore", 90);
        reactiveBridge.emitFraudEvent(instance.getSagaId(), req.getAccountId(), score, instance.getStatus().name());
        responseObserver.onNext(GrpcFraudReply.newBuilder()
                .setSagaId(instance.getSagaId())
                .setStatus(instance.getStatus().name())
                .setRiskScore(score)
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void streamFraudAlerts(GrpcAlertQuery req, StreamObserver<GrpcFraudAlert> responseObserver) {
        responseObserver.onNext(GrpcFraudAlert.newBuilder()
                .setAccountId(req.getAccountId())
                .setRiskScore(90)
                .setDecision("HOLD_HIGH_RISK")
                .build());
        responseObserver.onCompleted();
    }
}
