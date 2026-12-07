package com.banking.poc2.cloud;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.net.InetAddress;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * AWS EC2 & AWS Lambda serverless integration for POC 2 Payment Platform.
 * Invokes AWS Lambda Function URL via reactive WebClient protected by Resilience4j Circuit Breaker,
 * providing deterministic fallback when running locally without a live AWS Lambda endpoint.
 */
@Service
public class Poc2AwsCloudService {

    public static final String LAMBDA_CB_NAME = "poc2-aws-lambda-cb";
    public static final String FUNCTION_NAME = "poc2-payment-reconcile-lambda";

    public record LambdaInvocationResult(
            String status,
            String functionName,
            String awsRequestId,
            String domain,
            String batchId,
            String elasticIndex,
            String ec2Origin,
            int recordsProcessed,
            String circuitState,
            boolean fallbackUsed,
            String processedAt
    ) {}

    public record Ec2DeploymentSnapshot(
            String service,
            boolean ec2DeployMode,
            String region,
            String instanceId,
            String hostname,
            String lambdaEndpoint,
            String elasticIndex,
            String lambdaCircuitState
    ) {}

    private final WebClient lambdaWebClient;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final String lambdaUrl;
    private final String ec2Region;
    private final String ec2InstanceId;
    private final boolean ec2DeployMode;

    public Poc2AwsCloudService(
            WebClient.Builder webClientBuilder,
            BankingCircuitBreakerService circuitBreakerService,
            @Value("${banking.poc2.aws.lambda-url:http://localhost:9002/2015-03-31/functions/function/invocations}") String lambdaUrl,
            @Value("${banking.poc2.aws.ec2-region:us-east-1}") String ec2Region,
            @Value("${banking.poc2.aws.ec2-instance-id:ec2-banking-suite-local}") String ec2InstanceId,
            @Value("${banking.poc2.aws.ec2-deploy-mode:false}") boolean ec2DeployMode) {
        this.lambdaWebClient = webClientBuilder.baseUrl(lambdaUrl).build();
        this.circuitBreakerService = circuitBreakerService;
        this.lambdaUrl = lambdaUrl;
        this.ec2Region = ec2Region;
        this.ec2InstanceId = ec2InstanceId;
        this.ec2DeployMode = ec2DeployMode;
    }

    public Mono<LambdaInvocationResult> invokePaymentReconciliationLambda(
            String batchId,
            int recordsProcessed,
            ExchangeFunction customExchange) {
        String safeBatchId = (batchId == null || batchId.isBlank())
                ? "POC2-BATCH-" + UUID.randomUUID().toString().substring(0, 8)
                : batchId;
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.lambdaWebClient;

        Map<String, Object> payload = Map.of(
                "domain", "POC2_PAYMENT_RECONCILIATION",
                "batchId", safeBatchId,
                "elasticIndex", "poc2-payments",
                "ec2Origin", ec2InstanceId,
                "recordsProcessed", recordsProcessed
        );

        Mono<LambdaInvocationResult> upstream = client.post()
                .uri("")
                .bodyValue(payload)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .timeout(Duration.ofMillis(250))
                .retryWhen(Retry.backoff(1, Duration.ofMillis(15)))
                .map(resp -> new LambdaInvocationResult(
                        String.valueOf(resp.getOrDefault("status", "LAMBDA_PROCESSED")),
                        String.valueOf(resp.getOrDefault("functionName", FUNCTION_NAME)),
                        String.valueOf(resp.getOrDefault("awsRequestId", "aws-req-" + safeBatchId)),
                        String.valueOf(resp.getOrDefault("domain", "POC2_PAYMENT_RECONCILIATION")),
                        String.valueOf(resp.getOrDefault("batchId", safeBatchId)),
                        String.valueOf(resp.getOrDefault("elasticIndex", "poc2-payments")),
                        String.valueOf(resp.getOrDefault("ec2Origin", ec2InstanceId)),
                        parseInt(resp.get("recordsProcessed"), recordsProcessed),
                        circuitBreakerService.snapshot(LAMBDA_CB_NAME).state(),
                        false,
                        String.valueOf(resp.getOrDefault("processedAt", Instant.now().toString()))
                ));

        return circuitBreakerService.executeProtected(LAMBDA_CB_NAME, upstream, ex ->
                Mono.just(new LambdaInvocationResult(
                        "LAMBDA_CB_FALLBACK",
                        FUNCTION_NAME,
                        "local-fallback-" + UUID.randomUUID().toString().substring(0, 8),
                        "POC2_PAYMENT_RECONCILIATION",
                        safeBatchId,
                        "poc2-payments",
                        ec2InstanceId,
                        recordsProcessed,
                        circuitBreakerService.snapshot(LAMBDA_CB_NAME).state(),
                        true,
                        Instant.now().toString()
                )));
    }

    public Ec2DeploymentSnapshot ec2DeploymentSnapshot() {
        return new Ec2DeploymentSnapshot(
                "poc2-payment-platform",
                ec2DeployMode,
                ec2Region,
                ec2InstanceId,
                resolveHostname(),
                lambdaUrl,
                "poc2-payments",
                circuitBreakerService.snapshot(LAMBDA_CB_NAME).state()
        );
    }

    private static String resolveHostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (Exception ex) {
            return "ec2-host";
        }
    }

    private static int parseInt(Object val, int fallback) {
        if (val instanceof Number n) return n.intValue();
        if (val instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return fallback;
    }
}
