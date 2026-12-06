package com.banking.poc1.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc1.domain.AccountDomain.*;
import com.banking.poc1.service.OnboardingSagaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/v1/onboarding")
public class AccountController {

    public record OnboardRequest(
            @NotBlank String idempotencyKey,
            @NotBlank String fullName,
            @Email @NotBlank String email,
            @PositiveOrZero BigDecimal initialDeposit,
            boolean simulateFailure) {}

    public record BalanceAdjustRequest(@PositiveOrZero BigDecimal creditAmount) {}

    private final OnboardingSagaService sagaService;
    private final AccountRepository accountRepo;

    public AccountController(OnboardingSagaService sagaService, AccountRepository accountRepo) {
        this.sagaService = sagaService;
        this.accountRepo = accountRepo;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public SagaInstance startOnboarding(@Valid @RequestBody OnboardRequest req) {
        return sagaService.onboard(req.idempotencyKey(), req.fullName(), req.email(), req.initialDeposit(), req.simulateFailure());
    }

    @GetMapping("/accounts")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public List<BankAccountEntity> listAccounts() {
        return accountRepo.findAll();
    }

    @PostMapping("/accounts/{accountId}/credit")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public BigDecimal creditAccount(@PathVariable String accountId, @Valid @RequestBody BalanceAdjustRequest req) {
        return sagaService.adjustBalanceSafely(accountId, req.creditAmount());
    }
}
