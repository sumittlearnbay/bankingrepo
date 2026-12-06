package com.banking.lab.tx;

import com.banking.lab.tx.aspectj.AspectJTxConfig;
import com.banking.lab.tx.aspectj.AspectJTxConfig.AspectJPaymentService;
import com.banking.lab.tx.domain.TxLabEntities.*;
import com.banking.lab.tx.proxy.ProxyTxConfig;
import com.banking.lab.tx.proxy.ProxyTxConfig.ProxyPaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ProxyVsAspectJTransactionTest {

    @Test
    void proxyModeSelfInvocationIgnoresRequiresNewWhileDelegateHonorsIt() {
        try (ConfigurableApplicationContext ctx = SpringApplication.run(
                ProxyTxConfig.class,
                "--spring.datasource.url=jdbc:h2:mem:proxydb;DB_CLOSE_DELAY=-1",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=")) {

            var service = ctx.getBean(ProxyPaymentService.class);
            var paymentRepo = ctx.getBean(PaymentRepo.class);
            var auditRepo = ctx.getBean(AuditRepo.class);

            assertThrows(IllegalStateException.class,
                    () -> service.processWithSelfInvocationFailure("PROXY-SELF-1", new BigDecimal("100")));
            assertFalse(paymentRepo.existsByRefId("PROXY-SELF-1"));
            assertFalse(auditRepo.existsByRefId("PROXY-SELF-1"));

            assertThrows(IllegalStateException.class,
                    () -> service.processWithDelegateFix("PROXY-DELEGATE-1", new BigDecimal("200")));
            assertFalse(paymentRepo.existsByRefId("PROXY-DELEGATE-1"));
            assertTrue(auditRepo.existsByRefId("PROXY-DELEGATE-1"));

            assertThrows(CheckedBusinessException.class,
                    () -> service.rollbackOnCheckedException("ROLLBACK-CHK", new BigDecimal("300")));
            assertFalse(paymentRepo.existsByRefId("ROLLBACK-CHK"));

            assertThrows(NonFatalWarningException.class,
                    () -> service.commitDespiteNonFatalWarning("COMMIT-WARN", new BigDecimal("400")));
            assertTrue(paymentRepo.existsByRefId("COMMIT-WARN"));
            assertEquals(1L, service.countPaymentsReadOnly());
        }
    }

    @Test
    void aspectjModeInterceptsSelfInvocationAndCommitsRequiresNewIndependently() {
        try (ConfigurableApplicationContext ctx = SpringApplication.run(
                AspectJTxConfig.class,
                "--spring.datasource.url=jdbc:h2:mem:aspectjdb;DB_CLOSE_DELAY=-1",
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.datasource.username=sa",
                "--spring.datasource.password=")) {

            var service = ctx.getBean(AspectJPaymentService.class);
            var paymentRepo = ctx.getBean(PaymentRepo.class);
            var auditRepo = ctx.getBean(AuditRepo.class);

            assertThrows(IllegalStateException.class,
                    () -> service.processWithAspectJSelfInvocation("ASPECTJ-SELF-1", new BigDecimal("500")));

            assertFalse(paymentRepo.existsByRefId("ASPECTJ-SELF-1"));
            assertTrue(auditRepo.existsByRefId("ASPECTJ-SELF-1"));
        }
    }
}
