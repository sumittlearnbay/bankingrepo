package com.banking.lab.concurrency;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedCollection;
import java.util.SequencedMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.StructuredTaskScope;

public final class Java21LanguageLab {

    private Java21LanguageLab() {}

    public sealed interface AccountEvent permits AccountEvent.Created, AccountEvent.Transfer, AccountEvent.Frozen {
        record Created(String accountId, String owner) implements AccountEvent {}
        record Transfer(String from, String to, BigDecimal amount) implements AccountEvent {}
        record Frozen(String accountId, String reason) implements AccountEvent {}
    }

    public static String routeWithRecordPattern(AccountEvent event) {
        // Java 21 record patterns + switch with guarded when clauses
        return switch (event) {
            case AccountEvent.Created(var id, var owner) ->
                    "ONBOARD:" + id + ":" + owner;
            case AccountEvent.Transfer(var from, var to, var amt) when amt.compareTo(new BigDecimal("10000")) >= 0 ->
                    "HIGH_VALUE_WIRE:" + from + "->" + to;
            case AccountEvent.Transfer(var from, var to, var amt) ->
                    "STANDARD_TRANSFER:" + from + "->" + to + ":" + amt.toPlainString();
            case AccountEvent.Frozen(var id, var reason) ->
                    "FROZEN:" + id + ":" + reason;
        };
    }

    public static List<String> auditLogEndpoints(SequencedCollection<String> steps) {
        List<String> copy = new ArrayList<>(steps);
        return List.of(copy.getFirst(), copy.getLast(), String.join("<-", copy.reversed()));
    }

    public static SequencedMap<String, String> orderedSagaCheckpoints() {
        SequencedMap<String, String> checkpoints = new LinkedHashMap<>();
        checkpoints.putLast("STEP_2", "KYC_VERIFIED");
        checkpoints.putFirst("STEP_1", "CUSTOMER_REGISTERED");
        checkpoints.putLast("STEP_3", "ACCOUNT_ACTIVATED");
        return checkpoints;
    }

    public static final ScopedValue<String> TENANT_CONTEXT = ScopedValue.newInstance();

    public record StructuredSummary(String tenantId, String accountStatus, String riskTier) {}

    /**
     * Java 21 ScopedValue + StructuredTaskScope.ShutdownOnFailure (JEP 446 / JEP 453).
     */
    public static StructuredSummary evaluateWithStructuredConcurrency(String tenantId) throws Exception {
        return ScopedValue.where(TENANT_CONTEXT, tenantId).call(() -> {
            try (var scope = new StructuredTaskScope.ShutdownOnFailure()) {
                StructuredTaskScope.Subtask<String> accountTask = scope.fork(() ->
                        "ACTIVE_FOR_" + TENANT_CONTEXT.get());
                StructuredTaskScope.Subtask<String> riskTask = scope.fork(() ->
                        "LOW_RISK_" + TENANT_CONTEXT.get());
                scope.join();
                scope.throwIfFailed();
                return new StructuredSummary(TENANT_CONTEXT.get(), accountTask.get(), riskTask.get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (ExecutionException e) {
                throw new IllegalStateException("Structured subtask failed", e.getCause());
            }
        });
    }
}
