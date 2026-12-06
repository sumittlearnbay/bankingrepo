package com.banking.lab.concurrency;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

public final class ConcurrencyPrimitivesLab {

    private ConcurrencyPrimitivesLab() {}

    public record BenchmarkResult(String mode, int tasks, long elapsedMillis, int virtualThreadCount) {}

    /**
     * Compares a fixed platform thread pool vs virtual-thread-per-task executor for blocking I/O.
     */
    public static BenchmarkResult executeBlockingIoTasks(int tasks, int ioDelayMillis, boolean useVirtualThreads)
            throws InterruptedException {
        Instant start = Instant.now();
        CountDownLatch latch = new CountDownLatch(tasks);
        AtomicInteger virtualCount = new AtomicInteger();

        ExecutorService executor = useVirtualThreads
                ? Executors.newVirtualThreadPerTaskExecutor()
                : Executors.newFixedThreadPool(8);

        try (executor) {
            for (int i = 0; i < tasks; i++) {
                executor.submit(() -> {
                    try {
                        if (Thread.currentThread().isVirtual()) {
                            virtualCount.incrementAndGet();
                        }
                        Thread.sleep(ioDelayMillis);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await(15, TimeUnit.SECONDS);
        }

        long elapsed = Duration.between(start, Instant.now()).toMillis();
        return new BenchmarkResult(useVirtualThreads ? "VIRTUAL" : "PLATFORM_POOL_8", tasks, elapsed, virtualCount.get());
    }

    /**
     * ReentrantLock controls exclusive access to shared mutable account state (NOT an executor).
     * Preferred over synchronized when blocking inside critical sections on virtual threads.
     */
    public static final class LockedAccountBalance {
        private final ReentrantLock lock = new ReentrantLock();
        private BigDecimal balance;

        public LockedAccountBalance(BigDecimal initial) {
            this.balance = initial;
        }

        public boolean debit(BigDecimal amount) {
            lock.lock();
            try {
                if (balance.compareTo(amount) < 0) {
                    return false;
                }
                balance = balance.subtract(amount);
                return true;
            } finally {
                lock.unlock();
            }
        }

        public BigDecimal getBalance() {
            lock.lock();
            try {
                return balance;
            } finally {
                lock.unlock();
            }
        }
    }

    /**
     * Semaphore bounds concurrent access to scarce resources (e.g., DB connection pool / external KYC API).
     */
    public static final class ScarceConnectionPoolGate {
        private final Semaphore semaphore;
        private final AtomicInteger currentActive = new AtomicInteger();
        private final AtomicInteger maxObservedActive = new AtomicInteger();

        public ScarceConnectionPoolGate(int maxConnections) {
            this.semaphore = new Semaphore(maxConnections, true);
        }

        public String queryWithPermit(String queryId, long workMillis) throws InterruptedException {
            semaphore.acquire();
            try {
                int active = currentActive.incrementAndGet();
                maxObservedActive.accumulateAndGet(active, Math::max);
                Thread.sleep(workMillis);
                return "OK:" + queryId;
            } finally {
                currentActive.decrementAndGet();
                semaphore.release();
            }
        }

        public int getMaxObservedActive() {
            return maxObservedActive.get();
        }
    }

    public static final class SynchronizedCounter {
        private int count = 0;

        public synchronized void increment() {
            count++;
        }

        public synchronized int getCount() {
            return count;
        }
    }

    public static MapSummary parallelScoringWithCompletableFuture(List<String> txIds) {
        AtomicLong totalScore = new AtomicLong();
        ConcurrentHashMap<String, Integer> perTxScore = new ConcurrentHashMap<>();

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<Void>> futures = new ArrayList<>();
            for (String txId : txIds) {
                futures.add(CompletableFuture
                        .supplyAsync(() -> Math.abs(txId.hashCode()) % 100, vtExecutor)
                        .thenAccept(score -> {
                            perTxScore.put(txId, score);
                            totalScore.addAndGet(score);
                        }));
            }
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        }
        return new MapSummary(perTxScore.size(), totalScore.get(), perTxScore);
    }

    public record MapSummary(int count, long totalScore, ConcurrentHashMap<String, Integer> scores) {}
}
