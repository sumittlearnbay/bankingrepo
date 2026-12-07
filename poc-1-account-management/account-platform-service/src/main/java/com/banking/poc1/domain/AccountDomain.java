package com.banking.poc1.domain;

import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

public final class AccountDomain {

    private AccountDomain() {}

    public enum KycStatus { PENDING, VERIFIED, REJECTED, MANUAL_REVIEW }
    public enum AccountStatus { PENDING_ACTIVATION, ACTIVE, CANCELLED_MANUAL_REVIEW }

    @Entity
    @Table(name = "poc1_customers")
    public static class CustomerEntity {
        @Id
        private String customerId;
        private String fullName;
        private String email;
        @Enumerated(EnumType.STRING)
        private KycStatus kycStatus;
        private Instant createdAt;

        public CustomerEntity() {}
        public CustomerEntity(String customerId, String fullName, String email) {
            this.customerId = customerId;
            this.fullName = fullName;
            this.email = email;
            this.kycStatus = KycStatus.PENDING;
            this.createdAt = Instant.now();
        }
        public String getCustomerId() { return customerId; }
        public String getFullName() { return fullName; }
        public String getEmail() { return email; }
        public KycStatus getKycStatus() { return kycStatus; }
        public void setKycStatus(KycStatus kycStatus) { this.kycStatus = kycStatus; }
    }

    @Entity
    @Table(name = "poc1_accounts")
    public static class BankAccountEntity {
        @Id
        private String accountId;
        private String customerId;
        private String currency;
        private BigDecimal balance;
        @Enumerated(EnumType.STRING)
        private AccountStatus status;
        @Version
        private Long version;

        public BankAccountEntity() {}
        public BankAccountEntity(String accountId, String customerId, String currency, BigDecimal balance) {
            this.accountId = accountId;
            this.customerId = customerId;
            this.currency = currency;
            this.balance = balance;
            this.status = AccountStatus.PENDING_ACTIVATION;
        }
        public String getAccountId() { return accountId; }
        public String getCustomerId() { return customerId; }
        public String getCurrency() { return currency; }
        public BigDecimal getBalance() { return balance; }
        public void setBalance(BigDecimal balance) { this.balance = balance; }
        public AccountStatus getStatus() { return status; }
        public void setStatus(AccountStatus status) { this.status = status; }
        public Long getVersion() { return version; }
    }

    public interface CustomerRepository extends JpaRepository<CustomerEntity, String> {
        Optional<CustomerEntity> findByEmail(String email);
    }

    public interface AccountRepository extends JpaRepository<BankAccountEntity, String> {
        Optional<BankAccountEntity> findByCustomerId(String customerId);
    }
}
