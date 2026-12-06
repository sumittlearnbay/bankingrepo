package com.banking.platform.saga;

import org.reactivestreams.Publisher;
import org.reactivestreams.Subscriber;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Reactive Flux/Mono repository contract compatible with Spring Data JPA repositories
 * via {@link JpaFluxRepository} (analogous to Spring Data's {@code ReactiveCrudRepository}).
 */
public interface FluxRepository<T, ID> {

    Mono<T> findByIdMono(ID id);

    Flux<T> findAllFlux();

    Mono<T> saveMono(T entity);

    Flux<T> saveAllFlux(Publisher<? extends T> entities);

    Mono<Long> countMono();

    Mono<Void> deleteByIdMono(ID id);

    default void subscribeAll(Subscriber<? super T> subscriber) {
        Publisher<T> publisher = findAllFlux();
        publisher.subscribe(subscriber);
    }
}
