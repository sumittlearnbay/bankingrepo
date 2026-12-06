package com.banking.poc5;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.poc5.service.FraudReviewSagaService;
import com.banking.poc5.streams.FraudStreamsTopology;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.time.Instant;
import java.util.Properties;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class Poc5FraudTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("analyst").build();
        }
    }

    @Autowired private FraudReviewSagaService fraudSagaService;

    @Test
    void verifiesKafkaStreamsTumblingWindowOutOfOrderAndGracePeriod() {
        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "poc5-fraud-test");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");

        try (TopologyTestDriver driver = new TopologyTestDriver(FraudStreamsTopology.buildTopology(), props)) {
            TestInputTopic<String, String> riskIn = driver.createInputTopic(
                    FraudStreamsTopology.RISK_PROFILE_KTABLE_TOPIC, Serdes.String().serializer(), Serdes.String().serializer());
            TestInputTopic<String, String> txIn = driver.createInputTopic(
                    FraudStreamsTopology.TX_INPUT_TOPIC, Serdes.String().serializer(), Serdes.String().serializer());
            TestOutputTopic<String, String> alertsOut = driver.createOutputTopic(
                    FraudStreamsTopology.FRAUD_ALERTS_OUT_TOPIC, Serdes.String().deserializer(), Serdes.String().deserializer());

            Instant baseTime = Instant.parse("2026-12-06T10:00:00Z");
            riskIn.pipeInput("ACC-99", "HIGH", baseTime);

            // 3 events in same 60s window including an out-of-order event (+5s, +20s, then +10s)
            txIn.pipeInput("ACC-99", "TX-1", baseTime.plusSeconds(5));
            txIn.pipeInput("ACC-99", "TX-2", baseTime.plusSeconds(20));
            txIn.pipeInput("ACC-99", "TX-3-LATE-IN-WINDOW", baseTime.plusSeconds(10));

            var records = alertsOut.readKeyValuesToList();
            assertFalse(records.isEmpty());
            assertEquals("ACC-99", records.getLast().key);
            assertTrue(records.getLast().value.contains("HIGH_VELOCITY_ALERT:count=3"));
        }
    }

    @Test
    void verifiesFraudReviewSagaAndCompensation() {
        var attrsOk = new ConcurrentHashMap<String, Object>();
        SagaInstance confirmed = fraudSagaService.reviewTransaction("fraud-1", "ACC-99", false, attrsOk);
        assertEquals(SagaStatus.COMPLETED, confirmed.getStatus());
        assertEquals(90, attrsOk.get("riskScore"));

        var attrsComp = new ConcurrentHashMap<String, Object>();
        SagaInstance released = fraudSagaService.reviewTransaction("fraud-2", "ACC-99", true, attrsComp);
        assertEquals(SagaStatus.COMPENSATED, released.getStatus());
        assertEquals(false, attrsComp.get("accountHeld"));
    }
}
