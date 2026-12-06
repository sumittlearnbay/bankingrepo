package com.banking.lab.springcore;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "banking.lab")
public record BankingLabProperties(
        boolean featureEnabled,
        @NotBlank String defaultCurrency,
        @Min(1) @Max(10) int maxRetryAttempts
) {}
