package com.banking.poc2.api;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.poc2.service.PaymentSagaService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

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

    public PaymentController(PaymentSagaService paymentSagaService) {
        this.paymentSagaService = paymentSagaService;
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('CUSTOMER','OPERATOR','ADMIN')")
    public SagaInstance initiate(@Valid @RequestBody PaymentRequest req) {
        return paymentSagaService.executePayment(
                req.idempotencyKey(), req.senderAccount(), req.receiverAccount(), req.amount(), req.failLedger());
    }
}
