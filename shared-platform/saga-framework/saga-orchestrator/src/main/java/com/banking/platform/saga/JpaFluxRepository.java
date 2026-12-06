package com.banking.platform.saga;

import org.reactivestreams.Publisher;
import org.springframework.data.jpa.repository.JpaRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Spring Data JPA -> Reactive {@link FluxRepository} bridge class.
 * <p>
 * Note: Spring Data JPA explicitly rejects reactive {@code Mono}/{@code Flux} signatures declared
 * directly on a {@link JpaRepository} interface ({@code "Reactive Repositories are not supported by JPA"}).
 * Extending this {@code JpaFluxRepository<T, ID>} base class lets every POC keep ACID/XA
 * {@link JpaRepository} persistence while exposing non-blocking {@code Mono}/{@code Flux} streams
 * on {@link Schedulers#boundedElastic()}.
 */
public class JpaFluxRepository<T, ID> implements FluxRepository<T, ID> {

    private final JpaRepository<T, ID> jpaRepository;

    public JpaFluxRepository(JpaRepository<T, ID> jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    public JpaRepository<T, ID> jpa() {
        return jpaRepository;
    }

    @Override
    public Mono<T> findByIdMono(ID id) {
        return Mono.fromCallable(() -> jpaRepository.findById(id))
                .flatMap(Mono::justOrEmpty)
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Flux<T> findAllFlux() {
        return Flux.defer(() -> Flux.fromIterable(jpaRepository.findAll()))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<T> saveMono(T entity) {
        return Mono.fromCallable(() -> jpaRepository.save(entity))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Flux<T> saveAllFlux(Publisher<? extends T> entities) {
        return Flux.from(entities)
                .concatMap(this::saveMono);
    }

    @Override
    public Mono<Long> countMono() {
        return Mono.fromCallable(jpaRepository::count)
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    public Mono<Void> deleteByIdMono(ID id) {
        return Mono.fromRunnable(() -> jpaRepository.deleteById(id))
                .then()
                .subscribeOn(Schedulers.boundedElastic());
    }
}
