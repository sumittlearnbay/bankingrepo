package com.banking.lab.java17;

import com.banking.lab.java17.BankingDomain17.*;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class BankingDomain17Test {

    @Test
    void demonstratesRecordsSealedTypesPatternMatchingSwitchAndTextBlocks() {
        var cmd = new TransferCommand("TX-101", "ACC-1", "ACC-2", new BigDecimal("2500.00"));
        assertEquals("TX-101", cmd.transferId());

        PaymentOutcome approved = new Approved(cmd.transferId(), Instant.now());
        PaymentOutcome rejected = new Rejected("TX-102", "INSUFFICIENT_FUNDS");
        PaymentOutcome review = new PendingReview("TX-103", 82);

        assertEquals("APPROVED:TX-101", BankingDomain17.describeOutcome(approved));
        assertEquals("REJECTED:INSUFFICIENT_FUNDS", BankingDomain17.describeOutcome(rejected));
        assertEquals("REVIEW:score=82", BankingDomain17.describeOutcome(review));
        assertEquals("HIGH_PRIORITY_SETTLEMENT", BankingDomain17.routingPriority(Channel.SWIFT));

        String json = BankingDomain17.iso20022JsonTemplate(cmd);
        assertTrue(json.contains("\"transferId\": \"TX-101\""));
    }

    @Test
    void demonstratesStreamsTeeingAndOptional() {
        var commands = List.of(
                new TransferCommand("T1", "A1", "A2", new BigDecimal("500")),
                new TransferCommand("T2", "A1", "A3", new BigDecimal("1500")),
                new TransferCommand("T3", "A2", "A4", new BigDecimal("2500"))
        );

        LedgerSummary summary = BankingDomain17.summarizeHighValue(commands, new BigDecimal("1000"));
        assertEquals(2L, summary.count());
        assertEquals(new BigDecimal("4000"), summary.totalVolume());

        assertEquals("A1:300.00", BankingDomain17.findTopBeneficiary(
                Map.of("A1", new BigDecimal("300.00")), "A1").orElseThrow());
        assertTrue(BankingDomain17.findTopBeneficiary(Map.of(), "MISSING").isEmpty());
    }
}
