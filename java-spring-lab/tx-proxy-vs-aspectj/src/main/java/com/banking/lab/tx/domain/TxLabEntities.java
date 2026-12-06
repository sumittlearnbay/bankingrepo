package com.banking.lab.tx.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;

public final class TxLabEntities {

    private TxLabEntities() {}

    @Entity
    @Table(name = "tx_payments")
    public static class PaymentRecord {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String refId;
        private BigDecimal amount;

        public PaymentRecord() {}
        public PaymentRecord(String refId, BigDecimal amount) {
            this.refId = refId;
            this.amount = amount;
        }
        public Long getId() { return id; }
        public String getRefId() { return refId; }
        public BigDecimal getAmount() { return amount; }
    }

    @Entity
    @Table(name = "tx_audit_logs")
    public static class AuditLogRecord {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String refId;
        private String txName;

        public AuditLogRecord() {}
        public AuditLogRecord(String refId, String txName) {
            this.refId = refId;
            this.txName = txName;
        }
        public Long getId() { return id; }
        public String getRefId() { return refId; }
        public String getTxName() { return txName; }
    }

    public interface PaymentRepo extends JpaRepository<PaymentRecord, Long> {
        boolean existsByRefId(String refId);
    }

    public interface AuditRepo extends JpaRepository<AuditLogRecord, Long> {
        boolean existsByRefId(String refId);
    }

    public static class CheckedBusinessException extends Exception {
        public CheckedBusinessException(String message) { super(message); }
    }

    public static class NonFatalWarningException extends RuntimeException {
        public NonFatalWarningException(String message) { super(message); }
    }
}
