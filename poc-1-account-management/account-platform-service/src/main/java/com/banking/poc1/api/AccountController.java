package com.banking.poc1.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc1.domain.AccountDomain.*;
import com.banking.poc1.reactive.ReactiveAccountKycService;
import com.banking.poc1.reactive.ReactiveAccountKycService.AccountStreamEvent;
import com.banking.poc1.reactive.ReactiveAccountKycService.KycExternalCheck;
import com.banking.poc1.service.OnboardingSagaService;
import org.springframework.http.MediaType;
import reactor.core.publisher.Flux;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import reactor.core.publisher.Mono;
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
    private final ReactiveAccountKycService reactiveKyc;

    public AccountController(OnboardingSagaService sagaService, AccountRepository accountRepo, ReactiveAccountKycService reactiveKyc) {
        this.sagaService = sagaService;
        this.accountRepo = accountRepo;
        this.reactiveKyc = reactiveKyc;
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
    @GetMapping("/reactive/kyc-check")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<KycExternalCheck> reactiveKycCheck(@RequestParam String email) {
        return reactiveKyc.verifyKycWithWebClient(email, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "ACC-RX-1") String accountId) {
        return reactiveKyc.executeReactiveAccountPipeline(accountId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchAccounts(@RequestParam(defaultValue = "") String q) {
        return reactiveKyc.searchAccounts(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactiveKyc.circuitBreakerStatus();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Flux<AccountStreamEvent> streamAccounts() {
        return reactiveKyc.streamAccountEvents();
    }
}
