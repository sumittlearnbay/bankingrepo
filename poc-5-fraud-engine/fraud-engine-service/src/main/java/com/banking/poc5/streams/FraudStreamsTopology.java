package com.banking.poc5.streams;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.Topology;
import org.apache.kafka.streams.kstream.*;

import java.time.Duration;

/**
 * Real Kafka Streams topology featuring KStream, KTable, Tumbling Windows with grace period
 * for late/out-of-order events, and stateful velocity fraud aggregation.
 */
public final class FraudStreamsTopology {

    public static final String TX_INPUT_TOPIC = "fraud-transactions-in";
    public static final String RISK_PROFILE_KTABLE_TOPIC = "customer-risk-profiles";
    public static final String FRAUD_ALERTS_OUT_TOPIC = "fraud-alerts-out";

    private FraudStreamsTopology() {}

    public static Topology buildTopology() {
        StreamsBuilder builder = new StreamsBuilder();

        // KTable of customer baseline risk tier (e.g., "HIGH", "LOW")
        KTable<String, String> riskProfiles = builder.table(
                RISK_PROFILE_KTABLE_TOPIC,
                Consumed.with(Serdes.String(), Serdes.String()),
                Materialized.as("risk-profile-store")
        );

        KStream<String, String> txStream = builder.stream(
                TX_INPUT_TOPIC,
                Consumed.with(Serdes.String(), Serdes.String())
        );

        // Enrich stream with KTable risk tier
        KStream<String, String> enriched = txStream.leftJoin(
                riskProfiles,
                (txValue, tier) -> txValue + "|TIER=" + (tier == null ? "NORMAL" : tier),
                Joined.with(Serdes.String(), Serdes.String(), Serdes.String())
        );

        // Tumbling 60s window with 10s grace period for late-arriving / out-of-order events
        KTable<Windowed<String>, Long> velocityCounts = enriched
                .groupByKey(Grouped.with(Serdes.String(), Serdes.String()))
                .windowedBy(TimeWindows.ofSizeAndGrace(Duration.ofSeconds(60), Duration.ofSeconds(10)))
                .count(Materialized.as("tx-velocity-window-store"));

        velocityCounts
                .toStream()
                .filter((windowedKey, count) -> count != null && count >= 3)
                .map((windowedKey, count) -> KeyValue.pair(
                        windowedKey.key(),
                        "HIGH_VELOCITY_ALERT:count=" + count + ":windowStart=" + windowedKey.window().start()
                ))
                .to(FRAUD_ALERTS_OUT_TOPIC, Produced.with(Serdes.String(), Serdes.String()));

        return builder.build();
    }
}
