package com.banking.poc1.service;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.poc1.domain.AccountDomain.*;
import jakarta.annotation.PostConstruct;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

@Service
public class OnboardingSagaService {

    public static final String SAGA_TYPE = "POC1_ACCOUNT_ONBOARDING";

    private final SagaOrchestrator orchestrator;
    private final CustomerRepository customerRepo;
    private final AccountRepository accountRepo;
    private final ProducerTemplate camelProducer;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, ReentrantLock> accountLocks = new ConcurrentHashMap<>();

    public OnboardingSagaService(
            SagaOrchestrator orchestrator,
            CustomerRepository customerRepo,
            AccountRepository accountRepo,
            ProducerTemplate camelProducer,
            TransactionTemplate transactionTemplate) {
        this.orchestrator = orchestrator;
        this.customerRepo = customerRepo;
        this.accountRepo = accountRepo;
        this.camelProducer = camelProducer;
        this.transactionTemplate = transactionTemplate;
    }

    @PostConstruct
    void registerSaga() {
        orchestrator.registerDefinition(new SagaDefinition(
                SAGA_TYPE,
                List.of(
                        new SagaStep("CUSTOMER_REGISTRATION", this::registerCustomer, this::compensateCustomer),
                        new SagaStep("KYC_VERIFICATION", this::verifyKyc, null),
                        new SagaStep("CREATE_ACCOUNT", this::createAccount, this::compensateAccount),
                        new SagaStep("ACTIVATE_ACCOUNT", this::activateAccount, null),
                        new SagaStep("PUBLISH_ACCOUNT_EVENT", this::publishAccountEvent, null)
                ),
                RetryPolicy.defaultPolicy()
        ));
    }

    public SagaInstance onboard(String idempotencyKey, String fullName, String email, BigDecimal initialDeposit, boolean failActivation) {
        Map<String, Object> attrs = new ConcurrentHashMap<>();
        attrs.put("fullName", fullName);
        attrs.put("email", email);
        attrs.put("initialDeposit", initialDeposit);
        attrs.put("failActivation", failActivation);
        return orchestrator.startOrGet(SAGA_TYPE, idempotencyKey, email, attrs);
    }

    private StepResult registerCustomer(SagaContext ctx) {
        String customerId = "CUST-" + UUID.randomUUID().toString().substring(0, 8);
        ctx.attributes().put("customerId", customerId);
        customerRepo.save(new CustomerEntity(customerId, (String) ctx.attributes().get("fullName"), (String) ctx.attributes().get("email")));
        return StepResult.ok(customerId);
    }

    private void compensateCustomer(SagaContext ctx) {
        String customerId = (String) ctx.attributes().get("customerId");
        if (customerId != null) {
            customerRepo.findById(customerId).ifPresent(c -> {
                c.setKycStatus(KycStatus.MANUAL_REVIEW);
                customerRepo.save(c);
            });
        }
    }

    private StepResult verifyKyc(SagaContext ctx) {
        String email = (String) ctx.attributes().get("email");
        String outcome = camelProducer.requestBody("direct:kycVerify", email, String.class);
        String customerId = (String) ctx.attributes().get("customerId");
        customerRepo.findById(customerId).ifPresent(c -> {
            c.setKycStatus("VERIFIED".equals(outcome) ? KycStatus.VERIFIED : KycStatus.REJECTED);
            customerRepo.save(c);
        });
        return "VERIFIED".equals(outcome)
                ? StepResult.ok("KYC_VERIFIED")
                : StepResult.terminalFailure("KYC_REJECTED");
    }

    private StepResult createAccount(SagaContext ctx) {
        String customerId = (String) ctx.attributes().get("customerId");
        String accountId = "ACC-" + UUID.randomUUID().toString().substring(0, 8);
        ctx.attributes().put("accountId", accountId);
        BigDecimal deposit = (BigDecimal) ctx.attributes().getOrDefault("initialDeposit", BigDecimal.ZERO);
        accountRepo.save(new BankAccountEntity(accountId, customerId, "USD", deposit));
        return StepResult.ok(accountId);
    }

    private void compensateAccount(SagaContext ctx) {
        String accountId = (String) ctx.attributes().get("accountId");
        if (accountId != null) {
            accountRepo.findById(accountId).ifPresent(a -> {
                a.setStatus(AccountStatus.CANCELLED_MANUAL_REVIEW);
                accountRepo.save(a);
            });
        }
    }

    private StepResult activateAccount(SagaContext ctx) {
        if (Boolean.TRUE.equals(ctx.attributes().get("failActivation"))) {
            return StepResult.terminalFailure("Core banking activation timeout");
        }
        String accountId = (String) ctx.attributes().get("accountId");
        accountRepo.findById(accountId).ifPresent(a -> {
            a.setStatus(AccountStatus.ACTIVE);
            accountRepo.save(a);
        });
        return StepResult.ok("ACTIVATED:" + accountId);
    }

    private StepResult publishAccountEvent(SagaContext ctx) {
        return StepResult.ok("EVENT_PUBLISHED:" + ctx.attributes().get("accountId"));
    }

    /**
     * Thread-safe concurrent account balance update using ReentrantLock per accountId.
     */
    public BigDecimal adjustBalanceSafely(String accountId, BigDecimal delta) {
        ReentrantLock lock = accountLocks.computeIfAbsent(accountId, k -> new ReentrantLock());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> {
                BankAccountEntity acc = accountRepo.findById(accountId).orElseThrow();
                acc.setBalance(acc.getBalance().add(delta));
                accountRepo.save(acc);
                return acc.getBalance();
            });
        } finally {
            lock.unlock();
        }
    }
}
