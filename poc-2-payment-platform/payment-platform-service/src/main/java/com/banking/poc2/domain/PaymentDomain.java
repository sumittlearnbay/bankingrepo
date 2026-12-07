package com.banking.poc2.domain;

import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PaymentDomain {

    private PaymentDomain() {}

    public enum PaymentStatus { INITIATED, RESERVED, SETTLED, REVERSED }
    public enum OutboxStatus { PENDING, PUBLISHED }

    @Entity @Table(name = "poc2_wallet_accounts")
    public static class WalletAccount {
        @Id private String accountId;
        private BigDecimal availableBalance;
        private BigDecimal reservedBalance;
        @Version
        private Long version;

        public WalletAccount() {}
        public WalletAccount(String accountId, BigDecimal availableBalance) {
            this.accountId = accountId;
            this.availableBalance = availableBalance;
            this.reservedBalance = BigDecimal.ZERO;
        }
        public String getAccountId() { return accountId; }
        public BigDecimal getAvailableBalance() { return availableBalance; }
        public void setAvailableBalance(BigDecimal v) { this.availableBalance = v; }
        public BigDecimal getReservedBalance() { return reservedBalance; }
        public void setReservedBalance(BigDecimal v) { this.reservedBalance = v; }
        public Long getVersion() { return version; }
    }

    @Entity @Table(name = "poc2_payments")
    public static class PaymentOrder {
        @Id private String paymentId;
        private String senderAccount;
        private String receiverAccount;
        private BigDecimal amount;
        @Enumerated(EnumType.STRING)
        private PaymentStatus status;
        private Instant createdAt;

        public PaymentOrder() {}
        public PaymentOrder(String paymentId, String senderAccount, String receiverAccount, BigDecimal amount) {
            this.paymentId = paymentId;
            this.senderAccount = senderAccount;
            this.receiverAccount = receiverAccount;
            this.amount = amount;
            this.status = PaymentStatus.INITIATED;
            this.createdAt = Instant.now();
        }
        public String getPaymentId() { return paymentId; }
        public String getSenderAccount() { return senderAccount; }
        public String getReceiverAccount() { return receiverAccount; }
        public BigDecimal getAmount() { return amount; }
        public Instant getCreatedAt() { return createdAt; }
        public PaymentStatus getStatus() { return status; }
        public void setStatus(PaymentStatus status) { this.status = status; }
    }

    @Entity @Table(name = "poc2_ledger_entries")
    public static class LedgerEntry {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String paymentId;
        private String entryType;
        private BigDecimal amount;
        private Instant postedAt;

        public LedgerEntry() {}
        public LedgerEntry(String paymentId, String entryType, BigDecimal amount) {
            this.paymentId = paymentId;
            this.entryType = entryType;
            this.amount = amount;
            this.postedAt = Instant.now();
        }
        public String getEntryType() { return entryType; }
        public String getPaymentId() { return paymentId; }
    }

    @Entity @Table(name = "poc2_outbox_events")
    public static class PaymentOutboxEvent {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String aggregateId;
        private String eventType;
        @Enumerated(EnumType.STRING)
        private OutboxStatus status;

        public PaymentOutboxEvent() {}
        public PaymentOutboxEvent(String aggregateId, String eventType) {
            this.aggregateId = aggregateId;
            this.eventType = eventType;
            this.status = OutboxStatus.PENDING;
        }
        public OutboxStatus getStatus() { return status; }
        public void setStatus(OutboxStatus status) { this.status = status; }
    }

    public interface WalletRepository extends JpaRepository<WalletAccount, String> {}
    public interface PaymentOrderRepository extends JpaRepository<PaymentOrder, String> {}
    public interface LedgerRepository extends JpaRepository<LedgerEntry, Long> {
        List<LedgerEntry> findByPaymentId(String paymentId);
    }
    public interface OutboxRepository extends JpaRepository<PaymentOutboxEvent, Long> {
        List<PaymentOutboxEvent> findByStatus(OutboxStatus status);
    }
}
