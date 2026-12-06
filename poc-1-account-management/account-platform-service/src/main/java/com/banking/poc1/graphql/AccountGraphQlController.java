package com.banking.poc1.graphql;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc1.domain.AccountDomain.AccountRepository;
import com.banking.poc1.domain.AccountDomain.BankAccountEntity;
import com.banking.poc1.reactive.ReactiveAccountKycService;
import com.banking.poc1.reactive.ReactiveAccountKycService.AccountStreamEvent;
import com.banking.poc1.service.OnboardingSagaService;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.MutationMapping;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.graphql.data.method.annotation.SubscriptionMapping;
import org.springframework.stereotype.Controller;
import reactor.core.publisher.Flux;

import java.math.BigDecimal;
import java.util.List;

@Controller
public class AccountGraphQlController {

    public record BankAccountGql(String accountId, String customerId, String currency, String balance, String status) {}
    public record AccountSagaResult(String sagaId, String status) {}

    private final AccountRepository accountRepo;
    private final OnboardingSagaService sagaService;
    private final ReactiveAccountKycService reactiveKyc;

    public AccountGraphQlController(
            AccountRepository accountRepo,
            OnboardingSagaService sagaService,
            ReactiveAccountKycService reactiveKyc) {
        this.accountRepo = accountRepo;
        this.sagaService = sagaService;
        this.reactiveKyc = reactiveKyc;
    }

    @QueryMapping
    public List<BankAccountGql> accounts() {
        return accountRepo.findAll().stream()
                .map(a -> new BankAccountGql(a.getAccountId(), a.getCustomerId(), a.getCurrency(),
                        a.getBalance().toPlainString(), a.getStatus().name()))
                .toList();
    }

    @QueryMapping
    public BankAccountGql accountById(@Argument String accountId) {
        return accountRepo.findById(accountId)
                .map(a -> new BankAccountGql(a.getAccountId(), a.getCustomerId(), a.getCurrency(),
                        a.getBalance().toPlainString(), a.getStatus().name()))
                .orElse(null);
    }

    @MutationMapping
    public AccountSagaResult onboardCustomer(
            @Argument String idempotencyKey,
            @Argument String fullName,
            @Argument String email,
            @Argument String initialDeposit) {
        SagaInstance instance = sagaService.onboard(
                idempotencyKey, fullName, email, new BigDecimal(initialDeposit), false);
        reactiveKyc.emitAccountEvent(instance.getSagaId(), instance.getStatus().name());
        return new AccountSagaResult(instance.getSagaId(), instance.getStatus().name());
    }

    @SubscriptionMapping
    public Flux<AccountStreamEvent> accountEvents() {
        return reactiveKyc.streamAccountEvents();
    }
}
