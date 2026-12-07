package com.banking.lambda;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * AWS Lambda Java 21 Serverless Handler invoked from AWS EC2 / Spring Batch jobs in POC 2 and POC 4.
 * Supports direct Lambda SDK events as well as Lambda Function URL / API Gateway proxy payloads.
 */
public class BankingLambdaHandler implements RequestHandler<Map<String, Object>, Map<String, Object>> {

    @Override
    public Map<String, Object> handleRequest(Map<String, Object> event, Context context) {
        Map<String, Object> safeEvent = event != null ? event : Map.of();
        String domain = String.valueOf(safeEvent.getOrDefault("domain", "POC2_PAYMENT_RECONCILIATION"));
        String batchId = String.valueOf(safeEvent.getOrDefault("batchId", "BATCH-" + UUID.randomUUID().toString().substring(0, 8)));
        String elasticIndex = String.valueOf(safeEvent.getOrDefault("elasticIndex",
                domain.contains("POC4") ? "poc4-settlements" : "poc2-payments"));
        String ec2Origin = String.valueOf(safeEvent.getOrDefault("ec2Origin", "aws-ec2-banking-suite"));
        int recordsProcessed = parseInt(safeEvent.get("recordsProcessed"), 0);

        String awsRequestId = context != null && context.getAwsRequestId() != null
                ? context.getAwsRequestId()
                : "local-lambda-" + UUID.randomUUID().toString().substring(0, 8);
        String functionName = context != null && context.getFunctionName() != null
                ? context.getFunctionName()
                : (domain.contains("POC4") ? "poc4-settlement-clearing-lambda" : "poc2-payment-reconcile-lambda");

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "LAMBDA_PROCESSED");
        response.put("awsRequestId", awsRequestId);
        response.put("functionName", functionName);
        response.put("domain", domain);
        response.put("batchId", batchId);
        response.put("elasticIndex", elasticIndex);
        response.put("ec2Origin", ec2Origin);
        response.put("recordsProcessed", recordsProcessed);
        response.put("processedAt", Instant.now().toString());
        return response;
    }

    private static int parseInt(Object raw, int defaultVal) {
        if (raw instanceof Number n) return n.intValue();
        if (raw instanceof String s) {
            try { return Integer.parseInt(s.trim()); } catch (NumberFormatException ignored) {}
        }
        return defaultVal;
    }
}
