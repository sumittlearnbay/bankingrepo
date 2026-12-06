package com.banking.poc2.graphql;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc2.domain.PaymentDomain.WalletRepository;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PaymentStreamEvent;
import com.banking.poc2.service.PaymentSagaService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Controller
public class PaymentGraphQlController {

    public record WalletGql(String accountId, String availableBalance, String reservedBalance) {}
    public record PaymentSagaResult(String sagaId, String status) {}
    public record PaymentEventGql(String sagaId, String senderAccount, String receiverAccount, String amount, String status, String timestamp) {}

    private final WalletRepository walletRepo;
    private final PaymentSagaService paymentSagaService;
    private final ReactivePaymentClientAndStreamService reactiveService;

    public PaymentGraphQlController(
            WalletRepository walletRepo,
            PaymentSagaService paymentSagaService,
            ReactivePaymentClientAndStreamService reactiveService) {
        this.walletRepo = walletRepo;
        this.paymentSagaService = paymentSagaService;
        this.reactiveService = reactiveService;
    }

    @QueryMapping
    public List<WalletGql> wallets() {
        return walletRepo.findAll().stream()
                .map(w -> new WalletGql(w.getAccountId(), w.getAvailableBalance().toPlainString(), w.getReservedBalance().toPlainString()))
                .toList();
    }

    @QueryMapping
    public WalletGql walletById(@Argument String accountId) {
        return walletRepo.findById(accountId)
                .map(w -> new WalletGql(w.getAccountId(), w.getAvailableBalance().toPlainString(), w.getReservedBalance().toPlainString()))
                .orElse(null);
    }

    @MutationMapping
    public PaymentSagaResult executePayment(
            @Argument String idempotencyKey,
            @Argument String senderAccount,
            @Argument String receiverAccount,
            @Argument String amount) {
        BigDecimal amt = new BigDecimal(amount);
        SagaInstance instance = paymentSagaService.executePayment(
                idempotencyKey, senderAccount, receiverAccount, amt, false);
        reactiveService.emitPaymentEvent(new PaymentStreamEvent(
                instance.getSagaId(), senderAccount, receiverAccount, amt, instance.getStatus().name(), Instant.now()));
        return new PaymentSagaResult(instance.getSagaId(), instance.getStatus().name());
    }

    @SubscriptionMapping
    public Flux<PaymentEventGql> paymentEvents() {
        return reactiveService.streamPayments()
                .map(e -> new PaymentEventGql(
                        e.paymentId(), e.sender(), e.receiver(),
                        e.amount().toPlainString(), e.status(), e.timestamp().toString()));
    }
}
