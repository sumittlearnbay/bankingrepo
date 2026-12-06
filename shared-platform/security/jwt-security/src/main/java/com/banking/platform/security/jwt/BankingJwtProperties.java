package com.banking.platform.security.jwt;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "banking.security.jwt")
public record BankingJwtProperties(
        String issuerUri,
        String expectedAudience,
        List<String> publicPaths
) {
    public BankingJwtProperties {
        if (publicPaths == null) {
            publicPaths = List.of("/actuator/health", "/actuator/prometheus", "/v3/api-docs/**", "/swagger-ui/**");
        }
    }
}
