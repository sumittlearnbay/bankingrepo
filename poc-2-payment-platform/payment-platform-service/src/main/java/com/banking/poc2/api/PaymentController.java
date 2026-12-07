package com.banking.poc2.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PaymentStreamEvent;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PreCheckQuote;
import com.banking.poc2.service.PaymentSagaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import com.banking.platform.resilience.BankingCircuitBreakerService.CircuitBreakerSnapshot;
import com.banking.platform.saga.ReactiveOperatorsSupport.ReactivePipelineResult;
import com.banking.platform.search.BankingElasticSearchService.SearchResponse;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/payments")
public class PaymentController {

    public record PaymentRequest(
            @NotBlank String idempotencyKey,
            @NotBlank String senderAccount,
            @NotBlank String receiverAccount,
            @Positive BigDecimal amount,
            boolean failLedger) {}

    private final PaymentSagaService paymentSagaService;
    private final ReactivePaymentClientAndStreamService reactiveClient;

    public PaymentController(
            PaymentSagaService paymentSagaService,
            ReactivePaymentClientAndStreamService reactiveClient) {
        this.paymentSagaService = paymentSagaService;
        this.reactiveClient = reactiveClient;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public SagaInstance initiate(@Valid @RequestBody PaymentRequest req) {
        SagaInstance instance = paymentSagaService.executePayment(
                req.idempotencyKey(), req.senderAccount(), req.receiverAccount(), req.amount(), req.failLedger());
        reactiveClient.emitPaymentEvent(new PaymentStreamEvent(
                instance.getSagaId(), req.senderAccount(), req.receiverAccount(),
                req.amount(), instance.getStatus().name(), Instant.now()));
        return instance;
    }

    @GetMapping("/reactive/quote")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<PreCheckQuote> reactiveQuote(@RequestParam String sender, @RequestParam BigDecimal amount) {
        return reactiveClient.evaluatePreCheckWithWebClient(sender, amount, null);
    }

    @GetMapping("/reactive/pipeline")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<ReactivePipelineResult> reactivePipeline(@RequestParam(defaultValue = "PAY-RX-1") String paymentId) {
        return reactiveClient.executeReactivePaymentPipeline(paymentId, null);
    }

    @GetMapping("/search")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Mono<SearchResponse> searchPayments(@RequestParam(defaultValue = "") String q) {
        return reactiveClient.searchPayments(q, null);
    }

    @GetMapping("/circuit-breaker")
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public CircuitBreakerSnapshot circuitBreaker() {
        return reactiveClient.circuitBreakerStatus();
    }

    @GetMapping(value = "/reactive/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public Flux<PaymentStreamEvent> streamPayments() {
        return reactiveClient.streamPayments();
    }
}
