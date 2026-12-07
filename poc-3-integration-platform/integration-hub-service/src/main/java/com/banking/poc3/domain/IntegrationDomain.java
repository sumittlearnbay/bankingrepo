package com.banking.poc3.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Version;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public final class IntegrationDomain {

    private IntegrationDomain() {}

    @Entity
    @Table(name = "poc3_dispatch_records")
    public static class IntegrationDispatchRecord {
        @Id
        private String dispatchId;
        private String partnerCode;
        private String format;
        private String status;
        private Instant createdAt;
        @Version
        private Long version;

        public IntegrationDispatchRecord() {}

        public IntegrationDispatchRecord(String dispatchId, String partnerCode, String format, String status) {
            this.dispatchId = dispatchId;
            this.partnerCode = partnerCode;
            this.format = format;
            this.status = status;
            this.createdAt = Instant.now();
        }

        public String getDispatchId() { return dispatchId; }
        public String getPartnerCode() { return partnerCode; }
        public String getFormat() { return format; }
        public String getStatus() { return status; }
        public Instant getCreatedAt() { return createdAt; }
    }

    public interface IntegrationDispatchRepository extends JpaRepository<IntegrationDispatchRecord, String> {}
}
