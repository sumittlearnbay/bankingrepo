package com.banking.lab.tx.aspectj;

import com.banking.lab.tx.domain.TxLabEntities;
import com.banking.lab.tx.domain.TxLabEntities.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.AdviceMode;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;

@SpringBootApplication
@EntityScan(basePackageClasses = TxLabEntities.class)
@EnableJpaRepositories(basePackageClasses = TxLabEntities.class, considerNestedRepositories = true)
@EnableTransactionManagement(mode = AdviceMode.ASPECTJ)
public class AspectJTxConfig {

    @Service
    public static class AspectJPaymentService {
        private final PaymentRepo paymentRepo;
        private final AuditRepo auditRepo;

        public AspectJPaymentService(PaymentRepo paymentRepo, AuditRepo auditRepo) {
            this.paymentRepo = paymentRepo;
            this.auditRepo = auditRepo;
        }

        @Transactional
        public void processWithAspectJSelfInvocation(String refId, BigDecimal amount) {
            paymentRepo.save(new PaymentRecord(refId, amount));
            this.recordAuditRequiresNewSelf(refId);
            throw new IllegalStateException("Simulated outer failure after AspectJ self-invoked REQUIRES_NEW");
        }

        @Transactional(propagation = Propagation.REQUIRES_NEW)
        public void recordAuditRequiresNewSelf(String refId) {
            auditRepo.save(new AuditLogRecord(refId, TransactionSynchronizationManager.getCurrentTransactionName()));
        }
    }
}

