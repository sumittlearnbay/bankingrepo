package com.banking.platform.saga;

import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.reactivestreams.Subscription;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Shared Reactor utility demonstrating full Mono, Flux, and Reactive Streams Publisher.subscribe()
 * semantics with backpressure across all 6 banking POCs.
 */
public final class ReactiveOperatorsSupport {

    private ReactiveOperatorsSupport() {}

    public record ReactivePipelineResult(
            String domain,
            String monoZipSummary,
            String firstResponder,
            List<String> concatSequence,
            List<String> mergeResults,
            List<String> zippedPairs,
            List<List<String>> bufferedBatches,
            int reducedScore,
            long repositoryFluxCount,
            List<String> publisherSubscribedItems,
            String fallbackResult
    ) {}

    /**
     * Subscribes directly to any Reactive Streams {@link Publisher} using a manual
     * {@link Subscriber} with bounded {@link Subscription#request(long)} backpressure.
     */
    public static <T> List<T> subscribeWithBackpressure(Publisher<T> publisher, int batchSize) {
        int safeBatch = Math.max(1, batchSize);
        List<T> received = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();

        publisher.subscribe(new Subscriber<>() {
            private Subscription subscription;
            private int inBatch = 0;

            @Override
            public void onSubscribe(Subscription s) {
                this.subscription = s;
                s.request(safeBatch);
            }

            @Override
            public void onNext(T item) {
                received.add(item);
                inBatch++;
                if (inBatch >= safeBatch) {
                    inBatch = 0;
                    subscription.request(safeBatch);
                }
            }

            @Override
            public void onError(Throwable t) {
                errorRef.set(t);
                latch.countDown();
            }

            @Override
            public void onComplete() {
                latch.countDown();
            }
        });

        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for Publisher.subscribe completion");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted waiting for Publisher", e);
        }
        if (errorRef.get() != null) {
            throw new IllegalStateException("Publisher emitted error", errorRef.get());
        }
        return List.copyOf(received);
    }

    public static Mono<ReactivePipelineResult> executeAllOperatorsDemo(
            String domain,
            Flux<String> repoStream,
            Mono<Long> repoCount,
            Mono<String> primaryMono,
            Mono<String> secondaryMono,
            Mono<String> fallbackMono) {

        Mono<String> deferredMono = Mono.defer(() -> primaryMono)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .switchIfEmpty(Mono.just(domain + "-DEFAULT"));

        Mono<String> emptyHandled = Mono.<String>empty()
                .defaultIfEmpty(domain + "-READY");

        Mono<String> fastest = Mono.firstWithValue(
                deferredMono,
                secondaryMono
        );

        Mono<Void> barrier = Mono.when(deferredMono, secondaryMono);

        // Mono.zip combining 3 Monos + emptyHandled + barrier
        Mono<String> zipSummaryMono = barrier.then(
                Mono.zip(deferredMono, secondaryMono, emptyHandled)
                        .map(t -> t.getT1() + "+" + t.getT2() + " [" + t.getT3() + "]")
        );

        // Flux.concat (strict order)
        Flux<String> concatFlux = Flux.concat(
                Flux.just(domain + "-INIT"),
                Flux.fromIterable(List.of(domain + "-VALIDATE", domain + "-PERSIST")),
                repoStream.take(3)
        ).distinct();

        // Flux.merge (concurrent interleave)
        Flux<String> mergeFlux = Flux.merge(
                Mono.fromCallable(() -> domain + "-BRANCH-A"),
                Mono.fromCallable(() -> domain + "-BRANCH-B")
        );

        // Flux.zip (paired index + stage)
        Flux<String> zippedFlux = Flux.zip(
                Flux.range(1, 3),
                Flux.just("STEP_ONE", "STEP_TWO", "STEP_THREE"),
                (idx, label) -> idx + ":" + domain + ":" + label
        );

        // flatMapMany + concatMap + buffer + reduce
        Mono<List<List<String>>> bufferedMono = deferredMono
                .flatMapMany(seed -> Flux.just(seed, seed + "-CHECK", seed + "-ACK", seed + "-AUDIT"))
                .concatMap(Mono::just)
                .buffer(2)
                .collectList();

        Mono<Integer> reducedMono = Flux.range(1, 4)
                .filter(n -> n > 0)
                .reduce(0, Integer::sum);

        return Mono.zip(zipSummaryMono, fastest, repoCount.defaultIfEmpty(0L), fallbackMono.onErrorReturn(domain + "-FALLBACK"))
                .flatMap(t4 -> Mono.zip(
                        concatFlux.collectList(),
                        mergeFlux.collectList(),
                        zippedFlux.collectList(),
                        bufferedMono,
                        reducedMono
                ).map(t5 -> {
                    Publisher<String> publisher = Flux.fromIterable(t5.getT1());
                    List<String> subscribed = subscribeWithBackpressure(publisher, 2);
                    return new ReactivePipelineResult(
                            domain,
                            t4.getT1(),
                            t4.getT2(),
                            t5.getT1(),
                            t5.getT2(),
                            t5.getT3(),
                            t5.getT4(),
                            t5.getT5(),
                            t4.getT3(),
                            subscribed,
                            t4.getT4()
                    );
                }));
    }
}
