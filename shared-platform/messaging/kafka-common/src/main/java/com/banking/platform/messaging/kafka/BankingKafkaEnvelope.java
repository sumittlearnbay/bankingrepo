package com.banking.platform.messaging.kafka;

import java.time.Instant;
import java.util.UUID;

public record BankingKafkaEnvelope(
        String eventId,
        String eventType,
        String aggregateId,
        String correlationId,
        String traceParent,
        String payloadJson,
        Instant occurredAt
) {
    public static BankingKafkaEnvelope of(String eventType, String aggregateId, String correlationId, String payloadJson) {
        return new BankingKafkaEnvelope(
                UUID.randomUUID().toString(),
                eventType,
                aggregateId,
                correlationId,
                "",
                payloadJson,
                Instant.now()
        );
    }
}
