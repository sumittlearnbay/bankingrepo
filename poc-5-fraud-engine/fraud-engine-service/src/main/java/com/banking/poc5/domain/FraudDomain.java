package com.banking.poc5.domain;

import jakarta.persistence.Entity;
import jakarta.persistence.Version;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public final class FraudDomain {

    private FraudDomain() {}

    @Entity
    @Table(name = "poc5_fraud_cases")
    public static class FraudCaseRecord {
        @Id
        private String caseId;
        private String accountId;
        private int riskScore;
        private String decision;
        private Instant evaluatedAt;
        @Version
        private Long version;

        public FraudCaseRecord() {}

        public FraudCaseRecord(String caseId, String accountId, int riskScore, String decision) {
            this.caseId = caseId;
            this.accountId = accountId;
            this.riskScore = riskScore;
            this.decision = decision;
            this.evaluatedAt = Instant.now();
        }

        public String getCaseId() { return caseId; }
        public String getAccountId() { return accountId; }
        public int getRiskScore() { return riskScore; }
        public String getDecision() { return decision; }
        public Instant getEvaluatedAt() { return evaluatedAt; }
    }

    public interface FraudCaseRepository extends JpaRepository<FraudCaseRecord, String> {}
}
