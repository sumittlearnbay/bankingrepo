package com.banking.poc1.grpc;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc1.domain.AccountDomain.AccountRepository;
import com.banking.poc1.grpc.proto.*;
import com.banking.poc1.service.OnboardingSagaService;
import io.grpc.stub.StreamObserver;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class AccountGrpcServiceImpl extends AccountGrpcServiceGrpc.AccountGrpcServiceImplBase {

    private final OnboardingSagaService sagaService;
    private final AccountRepository accountRepo;

    public AccountGrpcServiceImpl(OnboardingSagaService sagaService, AccountRepository accountRepo) {
        this.sagaService = sagaService;
        this.accountRepo = accountRepo;
    }

    @Override
    public void onboardAccount(GrpcOnboardRequest request, StreamObserver<GrpcAccountReply> responseObserver) {
        SagaInstance instance = sagaService.onboard(
                request.getIdempotencyKey(),
                request.getFullName(),
                request.getEmail(),
                new BigDecimal(request.getInitialDeposit().isBlank() ? "0" : request.getInitialDeposit()),
                false
        );
        responseObserver.onNext(GrpcAccountReply.newBuilder()
                .setSagaId(instance.getSagaId())
                .setStatus(instance.getStatus().name())
                .setMessage("ONBOARDED_VIA_GRPC")
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void streamAccountBalanceUpdates(GrpcAccountQuery request, StreamObserver<GrpcBalanceUpdate> responseObserver) {
        accountRepo.findById(request.getAccountId()).ifPresentOrElse(
                acc -> responseObserver.onNext(GrpcBalanceUpdate.newBuilder()
                        .setAccountId(acc.getAccountId())
                        .setBalance(acc.getBalance().toPlainString())
                        .setStatus(acc.getStatus().name())
                        .build()),
                () -> responseObserver.onNext(GrpcBalanceUpdate.newBuilder()
                        .setAccountId(request.getAccountId())
                        .setBalance("0.00")
                        .setStatus("NOT_FOUND")
                        .build())
        );
        responseObserver.onCompleted();
    }
}
