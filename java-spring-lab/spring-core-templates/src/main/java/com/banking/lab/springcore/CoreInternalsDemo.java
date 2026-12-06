package com.banking.lab.springcore;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Scope;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public final class CoreInternalsDemo {

    private CoreInternalsDemo() {}

    @Target(ElementType.METHOD)
    @Retention(RetentionPolicy.RUNTIME)
    public @interface AuditTimed {}

    @Component
    public static class LifecycleTrackerBean implements BeanPostProcessor {
        private final List<String> events = new CopyOnWriteArrayList<>();

        @PostConstruct
        void init() { events.add("PostConstruct"); }

        @PreDestroy
        void destroy() { events.add("PreDestroy"); }

        @Override
        public Object postProcessBeforeInitialization(Object bean, String beanName) throws BeansException {
            if (bean instanceof PrototypeRequestToken) {
                events.add("BPP_BeforeInit:" + beanName);
            }
            return bean;
        }

        public List<String> getEvents() { return List.copyOf(events); }
    }

    @Component
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    public static class PrototypeRequestToken {
        private final String tokenId = UUID.randomUUID().toString();
        public String getTokenId() { return tokenId; }
    }

    public interface ComplianceEngine {
        String mode();
    }

    @Configuration
    public static class ProfileAndConditionalConfig {
        @Bean
        @Profile("!prod")
        public ComplianceEngine sandboxComplianceEngine() {
            return () -> "SANDBOX_COMPLIANCE";
        }

        @Bean
        @ConditionalOnProperty(prefix = "banking.lab", name = "feature-enabled", havingValue = "true")
        public String conditionalFeatureBanner(BankingLabProperties props) {
            return "FEATURE_ON:" + props.defaultCurrency() + ":retries=" + props.maxRetryAttempts();
        }
    }

    @Aspect
    @Component
    public static class AuditTimedAspect {
        private final List<String> interceptedMethods = new CopyOnWriteArrayList<>();

        @Around("@annotation(com.banking.lab.springcore.CoreInternalsDemo.AuditTimed)")
        public Object around(ProceedingJoinPoint pjp) throws Throwable {
            interceptedMethods.add(pjp.getSignature().getName());
            return pjp.proceed();
        }

        public List<String> getInterceptedMethods() { return List.copyOf(interceptedMethods); }
    }

    public record DomainActionEvent(String actionId, String detail) {}

    @Component
    public static class DomainEventListener {
        private final List<DomainActionEvent> immediateEvents = new CopyOnWriteArrayList<>();
        private final List<DomainActionEvent> afterCommitEvents = new CopyOnWriteArrayList<>();

        @EventListener
        public void onEvent(DomainActionEvent event) { immediateEvents.add(event); }

        @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
        public void onCommitted(DomainActionEvent event) { afterCommitEvents.add(event); }

        public List<DomainActionEvent> getImmediateEvents() { return List.copyOf(immediateEvents); }
        public List<DomainActionEvent> getAfterCommitEvents() { return List.copyOf(afterCommitEvents); }
    }

    @Service
    public static class AuditedActionService {
        private final ApplicationEventPublisher publisher;

        public AuditedActionService(ApplicationEventPublisher publisher) {
            this.publisher = publisher;
        }

        @AuditTimed
        public String executeAction(String actionId) {
            publisher.publishEvent(new DomainActionEvent(actionId, "EXECUTED"));
            return "DONE:" + actionId;
        }
    }
}
