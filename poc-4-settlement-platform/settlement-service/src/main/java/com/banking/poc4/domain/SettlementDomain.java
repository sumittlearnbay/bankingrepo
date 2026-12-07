package com.banking.poc4.domain;

import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.util.List;

public final class SettlementDomain {

    private SettlementDomain() {}

    public enum SettlementState { RESERVED, SETTLED, COMPENSATED }

    @Entity @Table(name = "poc4_settlements")
    public static class SettlementRecord {
        @Id private String settlementId;
        private BigDecimal amount;
        @Enumerated(EnumType.STRING)
        private SettlementState state;
        @Version
        private Long version;

        public SettlementRecord() {}
        public SettlementRecord(String settlementId, BigDecimal amount, SettlementState state) {
            this.settlementId = settlementId;
            this.amount = amount;
            this.state = state;
        }
        public String getSettlementId() { return settlementId; }
        public BigDecimal getAmount() { return amount; }
        public SettlementState getState() { return state; }
        public void setState(SettlementState state) { this.state = state; }
        public Long getVersion() { return version; }
    }

    @Entity @Table(name = "poc4_ledger")
    public static class SettlementLedgerEntry {
        @Id private String settlementId;
        private BigDecimal postedAmount;

        public SettlementLedgerEntry() {}
        public SettlementLedgerEntry(String settlementId, BigDecimal postedAmount) {
            this.settlementId = settlementId;
            this.postedAmount = postedAmount;
        }
        public String getSettlementId() { return settlementId; }
        public BigDecimal getPostedAmount() { return postedAmount; }
    }

    @Entity @Table(name = "poc4_outbox")
    public static class SettlementOutbox {
        @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
        private Long id;
        private String settlementId;
        private boolean published;

        public SettlementOutbox() {}
        public SettlementOutbox(String settlementId) {
            this.settlementId = settlementId;
            this.published = false;
        }
        public boolean isPublished() { return published; }
        public void setPublished(boolean published) { this.published = published; }
    }

    public interface SettlementRepo extends JpaRepository<SettlementRecord, String> {}
    public interface SettlementLedgerRepo extends JpaRepository<SettlementLedgerEntry, String> {}
    public interface SettlementOutboxRepo extends JpaRepository<SettlementOutbox, Long> {
        List<SettlementOutbox> findByPublishedFalse();
    }
}
