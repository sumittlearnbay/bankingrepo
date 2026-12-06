package com.banking.platform.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.tracing.Tracer;

public class BankingTelemetrySupport {

    private final MeterRegistry meterRegistry;
    private final Tracer tracer;

    public BankingTelemetrySupport(MeterRegistry meterRegistry, Tracer tracer) {
        this.meterRegistry = meterRegistry;
        this.tracer = tracer;
    }

    public void incrementDomainMetric(String metricName, String poc, String outcome) {
        Counter.builder(metricName)
                .tag("poc", poc)
                .tag("outcome", outcome)
                .register(meterRegistry)
                .increment();
    }

    public String currentTraceId() {
        var span = tracer.currentSpan();
        return span != null ? span.context().traceId() : "no-active-trace";
    }
}
