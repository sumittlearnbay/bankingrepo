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

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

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
    public record PagedAccountsResponse(List<BankAccountEntity> items, int page, int size, long totalElements, int totalPages, boolean hasNext) {}
    public record KycDocumentReceipt(String documentId, String originalFilename, String detectedType, long sizeBytes, Instant uploadedAt) {}
    public record AccountVersionedUpdate(long expectedVersion, @PositiveOrZero BigDecimal newBalance) {}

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

    @GetMapping("/accounts/page")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public PagedAccountsResponse listAccountsPaged(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        int clamped = Math.min(Math.max(size, 1), 100);
        Page<BankAccountEntity> slice = accountRepo.findAll(
                PageRequest.of(Math.max(page, 0), clamped, Sort.by(Sort.Direction.ASC, "accountId")));
        return new PagedAccountsResponse(
                slice.getContent(), slice.getNumber(), slice.getSize(),
                slice.getTotalElements(), slice.getTotalPages(), slice.hasNext());
    }

    @PutMapping("/accounts/{accountId}/versioned")
    @PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")
    public BankAccountEntity updateWithOptimisticLock(
            @PathVariable String accountId,
            @Valid @RequestBody AccountVersionedUpdate req) {
        BankAccountEntity existing = accountRepo.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown accountId: " + accountId));
        if (existing.getVersion() != null && !existing.getVersion().equals(req.expectedVersion())) {
            throw new ObjectOptimisticLockingFailureException(BankAccountEntity.class, accountId);
        }
        existing.setBalance(req.newBalance());
        return accountRepo.save(existing);
    }

    @PostMapping(value = "/kyc-documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public KycDocumentReceipt uploadKycDocument(@RequestParam("file") MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("KYC document file must not be empty.");
        }
        if (file.getSize() > 5L * 1024 * 1024) {
            throw new IllegalArgumentException("KYC document exceeds 5MB limit.");
        }
        byte[] header = file.getInputStream().readNBytes(4);
        String detectedType = detectSafeMagicType(header);
        if (detectedType == null) {
            throw new IllegalArgumentException("Unsupported file magic bytes. Only PDF, PNG, or JPEG allowed.");
        }
        String docId = "KYC-DOC-" + UUID.randomUUID().toString().substring(0, 8);
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "document";
        KycDocumentReceipt receipt = new KycDocumentReceipt(docId, original, detectedType, file.getSize(), Instant.now());
        return receipt;
    }

    private static String detectSafeMagicType(byte[] b) {
        if (b.length >= 4 && b[0] == 0x25 && b[1] == 0x50 && b[2] == 0x44 && b[3] == 0x46) return "application/pdf";
        if (b.length >= 4 && b[0] == (byte) 0x89 && b[1] == 0x50 && b[2] == 0x4E && b[3] == 0x47) return "image/png";
        if (b.length >= 2 && b[0] == (byte) 0xFF && b[1] == (byte) 0xD8) return "image/jpeg";
        return null;
    }
}
