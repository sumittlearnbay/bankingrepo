package com.banking.poc2.grpc;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc2.domain.PaymentDomain.WalletRepository;
import com.banking.poc2.grpc.proto.*;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PaymentStreamEvent;
import com.banking.poc2.service.PaymentSagaService;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;

@Service
public class PaymentGrpcServiceImpl extends PaymentGrpcServiceGrpc.PaymentGrpcServiceImplBase {

    private final PaymentSagaService paymentSagaService;
    private final WalletRepository walletRepo;
    private final ReactivePaymentClientAndStreamService reactiveService;

    public PaymentGrpcServiceImpl(
            PaymentSagaService paymentSagaService,
            WalletRepository walletRepo,
            ReactivePaymentClientAndStreamService reactiveService) {
        this.paymentSagaService = paymentSagaService;
        this.walletRepo = walletRepo;
        this.reactiveService = reactiveService;
    }

    @Override
    public void initiatePayment(GrpcPaymentRequest req, StreamObserver<GrpcPaymentReply> responseObserver) {
        BigDecimal amt = new BigDecimal(req.getAmount());
        SagaInstance saga = paymentSagaService.executePayment(
                req.getIdempotencyKey(), req.getSenderAccount(), req.getReceiverAccount(), amt, false);
        reactiveService.emitPaymentEvent(new PaymentStreamEvent(
                saga.getSagaId(), req.getSenderAccount(), req.getReceiverAccount(),
                amt, saga.getStatus().name(), Instant.now()));
        responseObserver.onNext(GrpcPaymentReply.newBuilder()
                .setSagaId(saga.getSagaId())
                .setStatus(saga.getStatus().name())
                .setMessage("Payment processed via gRPC")
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void streamPayments(GrpcWalletQuery req, StreamObserver<GrpcWalletSnapshot> responseObserver) {
        walletRepo.findById(req.getAccountId()).ifPresentOrElse(
                w -> responseObserver.onNext(GrpcWalletSnapshot.newBuilder()
                        .setAccountId(w.getAccountId())
                        .setAvailableBalance(w.getAvailableBalance().toPlainString())
                        .setReservedBalance(w.getReservedBalance().toPlainString())
                        .build()),
                () -> responseObserver.onNext(GrpcWalletSnapshot.newBuilder()
                        .setAccountId(req.getAccountId())
                        .setAvailableBalance("0.00")
                        .setReservedBalance("0.00")
                        .build())
        );
        responseObserver.onCompleted();
    }
}
