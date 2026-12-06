package com.banking.poc2.service;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.poc2.domain.PaymentDomain.*;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class PaymentSagaService {

    public static final String SAGA_TYPE = "POC2_REALTIME_PAYMENT";

    private final SagaOrchestrator orchestrator;
    private final WalletRepository walletRepo;
    private final PaymentOrderRepository paymentRepo;
    private final LedgerRepository ledgerRepo;
    private final OutboxRepository outboxRepo;
    private final Map<String, ReentrantLock> walletLocks = new ConcurrentHashMap<>();

    public PaymentSagaService(
            SagaOrchestrator orchestrator,
            WalletRepository walletRepo,
            PaymentOrderRepository paymentRepo,
            LedgerRepository ledgerRepo,
            OutboxRepository outboxRepo) {
        this.orchestrator = orchestrator;
        this.walletRepo = walletRepo;
        this.paymentRepo = paymentRepo;
        this.ledgerRepo = ledgerRepo;
        this.outboxRepo = outboxRepo;
    }

    @PostConstruct
    void registerSaga() {
        orchestrator.registerDefinition(new SagaDefinition(
                SAGA_TYPE,
                List.of(
                        new SagaStep("INITIATE_PAYMENT", this::initiatePayment, null),
                        new SagaStep("VALIDATE_REQUEST", this::validateRequest, null),
                        new SagaStep("RESERVE_FUNDS", this::reserveFunds, this::releaseReservation),
                        new SagaStep("DEBIT_SENDER", this::debitSender, this::refundSender),
                        new SagaStep("CREDIT_RECEIVER", this::creditReceiver, this::reverseReceiverCredit),
                        new SagaStep("UPDATE_LEDGER", this::updateLedger, this::postReversalLedger),
                        new SagaStep("CONFIRM_PAYMENT", this::confirmPayment, null)
                ),
                RetryPolicy.defaultPolicy()
        ));
    }

    public SagaInstance executePayment(
            String idempotencyKey, String sender, String receiver, BigDecimal amount, boolean failLedger) {
        Map<String, Object> attrs = new ConcurrentHashMap<>();
        attrs.put("sender", sender);
        attrs.put("receiver", receiver);
        attrs.put("amount", amount);
        attrs.put("failLedger", failLedger);
        return orchestrator.startOrGet(SAGA_TYPE, idempotencyKey, sender + "->" + receiver, attrs);
    }

    private StepResult initiatePayment(SagaContext ctx) {
        String paymentId = "PAY-" + UUID.randomUUID().toString().substring(0, 8);
        ctx.attributes().put("paymentId", paymentId);
        paymentRepo.save(new PaymentOrder(
                paymentId,
                (String) ctx.attributes().get("sender"),
                (String) ctx.attributes().get("receiver"),
                (BigDecimal) ctx.attributes().get("amount")
        ));
        return StepResult.ok(paymentId);
    }

    private StepResult validateRequest(SagaContext ctx) {
        String sender = (String) ctx.attributes().get("sender");
        String receiver = (String) ctx.attributes().get("receiver");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        try (var vt = Executors.newVirtualThreadPerTaskExecutor()) {
            var sFuture = CompletableFuture.supplyAsync(() -> walletRepo.existsById(sender), vt);
            var rFuture = CompletableFuture.supplyAsync(() -> walletRepo.existsById(receiver), vt);
            if (!sFuture.join() || !rFuture.join() || amount.signum() <= 0) {
                return StepResult.terminalFailure("Invalid accounts or amount");
            }
        }
        return StepResult.ok("VALIDATED");
    }

    private StepResult reserveFunds(SagaContext ctx) {
        String sender = (String) ctx.attributes().get("sender");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ReentrantLock lock = walletLocks.computeIfAbsent(sender, k -> new ReentrantLock());
        lock.lock();
        try {
            WalletAccount w = walletRepo.findById(sender).orElseThrow();
            if (w.getAvailableBalance().compareTo(amount) < 0) {
                return StepResult.terminalFailure("Insufficient funds");
            }
            w.setAvailableBalance(w.getAvailableBalance().subtract(amount));
            w.setReservedBalance(w.getReservedBalance().add(amount));
            walletRepo.save(w);
            return StepResult.ok("RESERVED");
        } finally {
            lock.unlock();
        }
    }

    private void releaseReservation(SagaContext ctx) {
        String sender = (String) ctx.attributes().get("sender");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ReentrantLock lock = walletLocks.computeIfAbsent(sender, k -> new ReentrantLock());
        lock.lock();
        try {
            WalletAccount w = walletRepo.findById(sender).orElseThrow();
            if (w.getReservedBalance().compareTo(amount) >= 0) {
                w.setReservedBalance(w.getReservedBalance().subtract(amount));
                w.setAvailableBalance(w.getAvailableBalance().add(amount));
                walletRepo.save(w);
            }
        } finally {
            lock.unlock();
        }
    }

    private StepResult debitSender(SagaContext ctx) {
        String sender = (String) ctx.attributes().get("sender");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ReentrantLock lock = walletLocks.computeIfAbsent(sender, k -> new ReentrantLock());
        lock.lock();
        try {
            WalletAccount w = walletRepo.findById(sender).orElseThrow();
            w.setReservedBalance(w.getReservedBalance().subtract(amount));
            walletRepo.save(w);
            return StepResult.ok("DEBITED");
        } finally {
            lock.unlock();
        }
    }

    private void refundSender(SagaContext ctx) {
        String sender = (String) ctx.attributes().get("sender");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ReentrantLock lock = walletLocks.computeIfAbsent(sender, k -> new ReentrantLock());
        lock.lock();
        try {
            WalletAccount w = walletRepo.findById(sender).orElseThrow();
            // Move refunded funds back into reserved so releaseReservation restores available cleanly
            w.setReservedBalance(w.getReservedBalance().add(amount));
            walletRepo.save(w);
        } finally {
            lock.unlock();
        }
    }

    private StepResult creditReceiver(SagaContext ctx) {
        String receiver = (String) ctx.attributes().get("receiver");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ReentrantLock lock = walletLocks.computeIfAbsent(receiver, k -> new ReentrantLock());
        lock.lock();
        try {
            WalletAccount w = walletRepo.findById(receiver).orElseThrow();
            w.setAvailableBalance(w.getAvailableBalance().add(amount));
            walletRepo.save(w);
            return StepResult.ok("CREDITED");
        } finally {
            lock.unlock();
        }
    }

    private void reverseReceiverCredit(SagaContext ctx) {
        String receiver = (String) ctx.attributes().get("receiver");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ReentrantLock lock = walletLocks.computeIfAbsent(receiver, k -> new ReentrantLock());
        lock.lock();
        try {
            WalletAccount w = walletRepo.findById(receiver).orElseThrow();
            w.setAvailableBalance(w.getAvailableBalance().subtract(amount));
            walletRepo.save(w);
        } finally {
            lock.unlock();
        }
    }

    @Transactional
    protected StepResult updateLedger(SagaContext ctx) {
        if (Boolean.TRUE.equals(ctx.attributes().get("failLedger"))) {
            return StepResult.terminalFailure("Ledger service rejected entry");
        }
        String paymentId = (String) ctx.attributes().get("paymentId");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ledgerRepo.save(new LedgerEntry(paymentId, "SETTLEMENT_POST", amount));
        outboxRepo.save(new PaymentOutboxEvent(paymentId, "PAYMENT_SETTLED"));
        return StepResult.ok("LEDGER_UPDATED");
    }

    private void postReversalLedger(SagaContext ctx) {
        String paymentId = (String) ctx.attributes().get("paymentId");
        BigDecimal amount = (BigDecimal) ctx.attributes().get("amount");
        ledgerRepo.save(new LedgerEntry(paymentId, "AUDITABLE_REVERSAL", amount));
        paymentRepo.findById(paymentId).ifPresent(p -> {
            p.setStatus(PaymentStatus.REVERSED);
            paymentRepo.save(p);
        });
    }

    private StepResult confirmPayment(SagaContext ctx) {
        String paymentId = (String) ctx.attributes().get("paymentId");
        paymentRepo.findById(paymentId).ifPresent(p -> {
            p.setStatus(PaymentStatus.SETTLED);
            paymentRepo.save(p);
        });
        return StepResult.ok("CONFIRMED");
    }

    @Transactional
    public int relayPendingOutbox() {
        List<PaymentOutboxEvent> pending = outboxRepo.findByStatus(OutboxStatus.PENDING);
        for (PaymentOutboxEvent evt : pending) {
            evt.setStatus(OutboxStatus.PUBLISHED);
            outboxRepo.save(evt);
        }
        return pending.size();
    }
}
