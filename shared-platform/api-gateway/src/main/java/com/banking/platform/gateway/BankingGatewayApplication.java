package com.banking.platform.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.Map;

@SpringBootApplication
public class BankingGatewayApplication {
    public static void main(String[] args) {
        SpringApplication.run(BankingGatewayApplication.class, args);
    }

    @Bean
    public KeyResolver userKeyResolver() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getHeaders().getFirst("X-Forwarded-For"))
                .defaultIfEmpty("anonymous");
    }

    @RestController
    public static class GatewayFallbackController {
        @RequestMapping("/fallback/{service}")
        public Mono<ResponseEntity<Map<String, Object>>> fallback(@PathVariable String service) {
            return Mono.just(ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of(
                    "service", service,
                    "status", "CIRCUIT_BREAKER_OPEN_FALLBACK",
                    "degraded", true
            )));
        }
    }
}
