package com.banking.lab.concurrency;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedCollection;
import java.util.SequencedMap;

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
}
