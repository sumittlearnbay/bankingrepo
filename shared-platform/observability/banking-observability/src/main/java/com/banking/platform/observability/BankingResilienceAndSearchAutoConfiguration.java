package com.banking.platform.observability;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import com.banking.platform.search.BankingElasticSearchService;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.micrometer.tagged.TaggedCircuitBreakerMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;

@AutoConfiguration
public class BankingResilienceAndSearchAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public CircuitBreakerRegistry bankingCircuitBreakerRegistry(ObjectProvider<MeterRegistry> meterRegistryProvider) {
        CircuitBreakerConfig defaultConfig = CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(3)
                .failureRateThreshold(50.0f)
                .waitDurationInOpenState(Duration.ofSeconds(10))
                .permittedNumberOfCallsInHalfOpenState(2)
                .automaticTransitionFromOpenToHalfOpenEnabled(true)
                .build();
        CircuitBreakerRegistry registry = CircuitBreakerRegistry.of(defaultConfig);
        meterRegistryProvider.ifAvailable(mr ->
                TaggedCircuitBreakerMetrics.ofCircuitBreakerRegistry(registry).bindTo(mr));
        return registry;
    }

    @Bean
    @ConditionalOnMissingBean
    public BankingCircuitBreakerService bankingCircuitBreakerService(CircuitBreakerRegistry registry) {
        return new BankingCircuitBreakerService(registry);
    }

    @Bean
    @ConditionalOnMissingBean
    public BankingElasticSearchService bankingElasticSearchService(
            ObjectProvider<WebClient.Builder> webClientBuilderProvider,
            BankingCircuitBreakerService circuitBreakerService,
            @Value("${banking.elasticsearch.uri:http://localhost:9200}") String elasticsearchUri) {
        WebClient.Builder builder = webClientBuilderProvider.getIfAvailable(WebClient::builder);
        return new BankingElasticSearchService(builder, circuitBreakerService, elasticsearchUri);
    }
}
