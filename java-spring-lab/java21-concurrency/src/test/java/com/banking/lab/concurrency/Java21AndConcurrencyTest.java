package com.banking.lab.concurrency;

import com.banking.lab.concurrency.ConcurrencyPrimitivesLab.*;
import com.banking.lab.concurrency.Java21LanguageLab.AccountEvent;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class Java21AndConcurrencyTest {

    @Test
    void demonstratesJava21RecordPatternsAndSequencedCollections() {
        assertEquals("HIGH_VALUE_WIRE:A1->A2", Java21LanguageLab.routeWithRecordPattern(
                new AccountEvent.Transfer("A1", "A2", new BigDecimal("25000"))));
        assertEquals("STANDARD_TRANSFER:A1->A2:150", Java21LanguageLab.routeWithRecordPattern(
                new AccountEvent.Transfer("A1", "A2", new BigDecimal("150"))));

        List<String> endpoints = Java21LanguageLab.auditLogEndpoints(List.of("INIT", "KYC", "ACTIVE"));
        assertEquals(List.of("INIT", "ACTIVE", "ACTIVE<-KYC<-INIT"), endpoints);

        var checkpoints = Java21LanguageLab.orderedSagaCheckpoints();
        assertEquals("STEP_1", checkpoints.firstEntry().getKey());
        assertEquals("STEP_3", checkpoints.lastEntry().getKey());
    }

    @Test
    void comparesPlatformPoolVsVirtualThreadsForBlockingIo() throws InterruptedException {
        BenchmarkResult platform = ConcurrencyPrimitivesLab.executeBlockingIoTasks(40, 40, false);
        BenchmarkResult virtual = ConcurrencyPrimitivesLab.executeBlockingIoTasks(40, 40, true);

        assertEquals(0, platform.virtualThreadCount());
        assertEquals(40, virtual.virtualThreadCount());
        assertTrue(virtual.elapsedMillis() < platform.elapsedMillis(),
                () -> "Expected virtual threads (" + virtual.elapsedMillis()
                        + "ms) to outperform 8-thread pool (" + platform.elapsedMillis() + "ms)");
    }

    @Test
    void demonstratesReentrantLockAndSynchronizedExclusiveState() throws InterruptedException {
        var balance = new LockedAccountBalance(new BigDecimal("1000"));
        var syncCounter = new SynchronizedCounter();
        int threads = 20;
        var latch = new CountDownLatch(threads);

        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                exec.submit(() -> {
                    try {
                        balance.debit(new BigDecimal("100"));
                        syncCounter.increment();
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
        }

        // Only 10 of 20 $100 debits can succeed on a $1000 balance
        assertEquals(new BigDecimal("0"), balance.getBalance());
        assertEquals(20, syncCounter.getCount());
    }

    @Test
    void demonstratesSemaphoreScarceResourceCap() throws InterruptedException {
        var gate = new ScarceConnectionPoolGate(3);
        int requests = 15;
        var latch = new CountDownLatch(requests);

        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                final int idx = i;
                exec.submit(() -> {
                    try {
                        gate.queryWithPermit("Q-" + idx, 15);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
        }

        assertTrue(gate.getMaxObservedActive() <= 3, "Semaphore must cap active permits at 3");
        assertTrue(gate.getMaxObservedActive() >= 2, "Expected concurrent use up to semaphore limit");
    }

    @Test
    void demonstratesCompletableFutureAtomicAndConcurrentHashMap() {
        var summary = ConcurrencyPrimitivesLab.parallelScoringWithCompletableFuture(
                List.of("TX-1", "TX-2", "TX-3", "TX-4"));
        assertEquals(4, summary.count());
        assertEquals(4, summary.scores().size());
        assertTrue(summary.totalScore() >= 0);
    }

    @Test
    void demonstratesJava21StructuredConcurrencyAndScopedValue() throws Exception {
        var summary = Java21LanguageLab.evaluateWithStructuredConcurrency("TENANT-US-01");
        assertEquals("TENANT-US-01", summary.tenantId());
        assertEquals("ACTIVE_FOR_TENANT-US-01", summary.accountStatus());
        assertEquals("LOW_RISK_TENANT-US-01", summary.riskTier());
    }
}
