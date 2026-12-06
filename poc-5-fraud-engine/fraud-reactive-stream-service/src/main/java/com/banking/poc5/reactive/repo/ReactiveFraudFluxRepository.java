package com.banking.poc5.reactive.repo;

import com.banking.poc5.reactive.service.ReactiveFraudScoringService.FraudAlertEvent;
import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Repository
public class ReactiveFraudFluxRepository {

    private final Map<String, FraudAlertEvent> store = new ConcurrentHashMap<>();

    public Mono<FraudAlertEvent> saveMono(FraudAlertEvent event) {
        return Mono.fromCallable(() -> {
            store.put(event.alertId(), event);
            return event;
        });
    }

    public Flux<FraudAlertEvent> saveAllFlux(Publisher<? extends FraudAlertEvent> publisher) {
        return Flux.from(publisher).concatMap(this::saveMono);
    }

    public Mono<FraudAlertEvent> findByIdMono(String alertId) {
        return Mono.defer(() -> Mono.justOrEmpty(store.get(alertId)));
    }

    public Flux<FraudAlertEvent> findAllFlux() {
        return Flux.defer(() -> Flux.fromIterable(store.values()));
    }

    public Mono<Long> countMono() {
        return Mono.fromSupplier(() -> (long) store.size());
    }

    public void subscribeAll(Subscriber<? super FraudAlertEvent> subscriber) {
        Publisher<FraudAlertEvent> publisher = findAllFlux();
        publisher.subscribe(subscriber);
    }
}
