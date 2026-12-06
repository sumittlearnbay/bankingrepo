package com.banking.lab.java17;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public final class BankingDomain17 {

    private BankingDomain17() {}

    public record TransferCommand(String transferId, String fromAccount, String toAccount, BigDecimal amount) {
        public TransferCommand {
            if (amount == null || amount.signum() <= 0) {
                throw new IllegalArgumentException("Transfer amount must be positive");
            }
        }
    }

    public sealed interface PaymentOutcome permits Approved, Rejected, PendingReview {}

    public record Approved(String transferId, Instant settledAt) implements PaymentOutcome {}
    public record Rejected(String transferId, String reasonCode) implements PaymentOutcome {}
    public record PendingReview(String transferId, int riskScore) implements PaymentOutcome {}

    public static String describeOutcome(PaymentOutcome outcome) {
        // Java 17 pattern matching for instanceof
        if (outcome instanceof Approved a) {
            return "APPROVED:" + a.transferId();
        } else if (outcome instanceof Rejected r) {
            return "REJECTED:" + r.reasonCode();
        } else if (outcome instanceof PendingReview p) {
            return "REVIEW:score=" + p.riskScore();
        }
        throw new IllegalStateException("Unreachable sealed hierarchy branch");
    }

    public enum Channel { WEB, MOBILE, SWIFT, PARTNER_API }

    public static String routingPriority(Channel channel) {
        // Java 17 switch expression
        return switch (channel) {
            case SWIFT -> "HIGH_PRIORITY_SETTLEMENT";
            case WEB, MOBILE -> "REALTIME_RETAIL";
            case PARTNER_API -> "GATEWAY_THROTTLED";
        };
    }

    public static String iso20022JsonTemplate(TransferCommand cmd) {
        // Java 17 text block
        return """
                {
                  "transferId": "%s",
                  "from": "%s",
                  "to": "%s",
                  "amount": %s
                }
                """.formatted(cmd.transferId(), cmd.fromAccount(), cmd.toAccount(), cmd.amount());
    }

    public record LedgerSummary(long count, BigDecimal totalVolume) {}

    public static LedgerSummary summarizeHighValue(List<TransferCommand> commands, BigDecimal threshold) {
        List<TransferCommand> filtered = commands.stream()
                .filter(c -> c.amount().compareTo(threshold) >= 0)
                .toList();

        return filtered.stream().collect(Collectors.teeing(
                Collectors.counting(),
                Collectors.reducing(BigDecimal.ZERO, TransferCommand::amount, BigDecimal::add),
                LedgerSummary::new
        ));
    }

    public static Optional<String> findTopBeneficiary(Map<String, BigDecimal> balances, String accountId) {
        return Optional.ofNullable(balances.get(accountId))
                .filter(bal -> bal.compareTo(BigDecimal.ZERO) > 0)
                .map(bal -> accountId + ":" + bal.toPlainString());
    }
}
