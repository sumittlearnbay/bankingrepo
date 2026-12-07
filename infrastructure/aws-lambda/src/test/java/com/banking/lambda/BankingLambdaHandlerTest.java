package com.banking.lambda;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BankingLambdaHandlerTest {

    @Test
    void processesPoc2AndPoc4ServerlessBatchPayloads() {
        BankingLambdaHandler handler = new BankingLambdaHandler();

        Map<String, Object> poc2Reply = handler.handleRequest(Map.of(
                "domain", "POC2_PAYMENT_RECONCILIATION",
                "batchId", "PAY-EOD-01",
                "recordsProcessed", 42,
                "ec2Origin", "ec2-t3-xlarge-us-east-1"
        ), null);
        assertEquals("LAMBDA_PROCESSED", poc2Reply.get("status"));
        assertEquals("poc2-payments", poc2Reply.get("elasticIndex"));
        assertEquals(42, poc2Reply.get("recordsProcessed"));
        assertEquals("poc2-payment-reconcile-lambda", poc2Reply.get("functionName"));

        Map<String, Object> poc4Reply = handler.handleRequest(Map.of(
                "domain", "POC4_SETTLEMENT_CLEARING",
                "batchId", "SET-EOD-01",
                "recordsProcessed", 15
        ), null);
        assertEquals("LAMBDA_PROCESSED", poc4Reply.get("status"));
        assertEquals("poc4-settlements", poc4Reply.get("elasticIndex"));
        assertEquals("poc4-settlement-clearing-lambda", poc4Reply.get("functionName"));
    }
}
