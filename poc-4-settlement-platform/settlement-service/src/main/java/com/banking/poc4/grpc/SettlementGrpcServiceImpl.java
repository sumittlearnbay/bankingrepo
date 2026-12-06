package com.banking.poc4.grpc;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc4.grpc.proto.*;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService;
import com.banking.poc4.service.SettlementSagaService;
import com.banking.poc4.service.SettlementSagaService.ReconciliationReport;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class SettlementGrpcServiceImpl extends SettlementGrpcServiceGrpc.SettlementGrpcServiceImplBase {

    private final SettlementSagaService settlementService;
    private final ReactiveSettlementNotifierService reactiveNotifier;

    public SettlementGrpcServiceImpl(
            SettlementSagaService settlementService,
            ReactiveSettlementNotifierService reactiveNotifier) {
        this.settlementService = settlementService;
        this.reactiveNotifier = reactiveNotifier;
    }

    @Override
    public void executeSettlement(GrpcSettlementRequest req, StreamObserver<GrpcSettlementReply> responseObserver) {
        BigDecimal amt = new BigDecimal(req.getAmount());
        SagaInstance instance = settlementService.settle(
                req.getIdempotencyKey(), req.getSettlementId(), amt, false);
        reactiveNotifier.emitSettlementEvent(req.getSettlementId(), amt.toPlainString(), instance.getStatus().name());
        responseObserver.onNext(GrpcSettlementReply.newBuilder()
                .setSagaId(instance.getSagaId())
                .setStatus(instance.getStatus().name())
                .setSettlementId(req.getSettlementId())
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getReconciliation(GrpcReconcileRequest req, StreamObserver<GrpcReconcileReply> responseObserver) {
        ReconciliationReport report = settlementService.runFinancialReconciliation();
        responseObserver.onNext(GrpcReconcileReply.newBuilder()
                .setTotalSettled(report.totalSettled().toPlainString())
                .setTotalLedger(report.totalLedger().toPlainString())
                .setBalanced(report.balanced())
                .build());
        responseObserver.onCompleted();
    }
}
