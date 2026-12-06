package com.banking.lab.tx.proxy;

import com.banking.lab.tx.domain.TxLabEntities;
import com.banking.lab.tx.domain.TxLabEntities.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.AdviceMode;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;

@SpringBootApplication
@EntityScan(basePackageClasses = TxLabEntities.class)
@EnableJpaRepositories(basePackageClasses = TxLabEntities.class, considerNestedRepositories = true)
@EnableTransactionManagement(mode = AdviceMode.PROXY)
public class ProxyTxConfig {

    @Service
    public static class AuditDelegateService {
        private final AuditRepo auditRepo;

        public AuditDelegateService(AuditRepo auditRepo) {
            this.auditRepo = auditRepo;
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void recordAuditInNewTx(String refId) {
            auditRepo.save(new AuditLogRecord(refId, TransactionSynchronizationManager.getCurrentTransactionName()));
        }
    }

    @Service
    public static class ProxyPaymentService {
        private final PaymentRepo paymentRepo;
        private final AuditRepo auditRepo;
        private final AuditDelegateService auditDelegate;

        public ProxyPaymentService(PaymentRepo paymentRepo, AuditRepo auditRepo, AuditDelegateService auditDelegate) {
            this.paymentRepo = paymentRepo;
            this.auditRepo = auditRepo;
            this.auditDelegate = auditDelegate;
        }

        @Transactional
        public void processWithSelfInvocationFailure(String refId, BigDecimal amount) {
            paymentRepo.save(new PaymentRecord(refId, amount));
            this.recordAuditRequiresNewSelf(refId);
            throw new IllegalStateException("Simulated failure after self-invoked REQUIRES_NEW");
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void recordAuditRequiresNewSelf(String refId) {
            auditRepo.save(new AuditLogRecord(refId, TransactionSynchronizationManager.getCurrentTransactionName()));
        }

        @Transactional
        public void processWithDelegateFix(String refId, BigDecimal amount) {
            paymentRepo.save(new PaymentRecord(refId, amount));
            auditDelegate.recordAuditInNewTx(refId);
            throw new IllegalStateException("Simulated failure after delegated REQUIRES_NEW");
        }

        @Transactional(rollbackFor = CheckedBusinessException.class)
        public void rollbackOnCheckedException(String refId, BigDecimal amount) throws CheckedBusinessException {
            paymentRepo.save(new PaymentRecord(refId, amount));
            throw new CheckedBusinessException("Compliance hold");
        }

        @Transactional(noRollbackFor = NonFatalWarningException.class)
        public void commitDespiteNonFatalWarning(String refId, BigDecimal amount) {
            paymentRepo.save(new PaymentRecord(refId, amount));
            throw new NonFatalWarningException("Soft limit exceeded");
        }

        @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
        public long countPaymentsReadOnly() {
            return paymentRepo.count();
        }
    }
}

