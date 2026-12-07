package com.banking.platform.search;

import com.banking.platform.resilience.BankingCircuitBreakerService;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Shared Elasticsearch integration across all 6 POCs.
 * Executes real Elasticsearch REST API calls ({@code PUT /{index}/_doc/{id}} and
 * {@code POST /{index}/_search} with {@code multi_match} DSL) inside a Resilience4j
 * Circuit Breaker, automatically falling back to an in-memory indexed mirror when
 * Elasticsearch is offline or the circuit breaker transitions to {@code OPEN}.
 */
public class BankingElasticSearchService {

    public record SearchResponse(
            String index,
            String query,
            String source,
            String circuitState,
            int totalHits,
            List<ElasticBankingDocument> hits
    ) {}

    private final WebClient webClient;
    private final BankingCircuitBreakerService circuitBreakerService;
    private final Map<String, Map<String, ElasticBankingDocument>> localMirror = new ConcurrentHashMap<>();

    public BankingElasticSearchService(
            WebClient.Builder webClientBuilder,
            BankingCircuitBreakerService circuitBreakerService,
            String elasticsearchUri) {
        this.webClient = webClientBuilder.baseUrl(elasticsearchUri).build();
        this.circuitBreakerService = circuitBreakerService;
    }

    public Mono<ElasticBankingDocument> indexDocument(
            String index,
            ElasticBankingDocument document,
            ExchangeFunction customExchange) {
        ElasticBankingDocument normalized = document.indexedAt() == null
                ? new ElasticBankingDocument(
                document.id(), document.poc(), document.entityType(),
                document.title(), document.content(), document.status(),
                Instant.now(), document.attributes() == null ? Map.of() : document.attributes())
                : document;

        localMirror.computeIfAbsent(index, k -> new ConcurrentHashMap<>())
                .put(normalized.id(), normalized);

        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        String cbName = "elasticsearch-" + index;
        Mono<ElasticBankingDocument> esPut = client.put()
                .uri("/{index}/_doc/{id}", index, normalized.id())
                .bodyValue(normalized)
                .retrieve()
                .bodyToMono(Map.class)
                .timeout(Duration.ofMillis(200))
                .map(resp -> normalized);

        return circuitBreakerService.executeProtected(cbName, esPut, ex -> Mono.just(normalized));
    }

    public Mono<SearchResponse> search(
            String index,
            String queryText,
            ExchangeFunction customExchange) {
        String safeQuery = queryText == null ? "" : queryText.trim();
        WebClient client = customExchange != null
                ? WebClient.builder().exchangeFunction(customExchange).build()
                : this.webClient;

        Map<String, Object> dsl = safeQuery.isEmpty()
                ? Map.of("query", Map.of("match_all", Map.of()), "size", 25)
                : Map.of("query", Map.of("multi_match", Map.of(
                "query", safeQuery,
                "fields", List.of("id^2", "title^2", "content", "status", "entityType", "poc")
        )), "size", 25);

        String cbName = "elasticsearch-" + index;
        Mono<SearchResponse> esSearch = client.post()
                .uri("/{index}/_search", index)
                .bodyValue(dsl)
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .timeout(Duration.ofMillis(200))
                .map(body -> {
                    List<ElasticBankingDocument> hits = extractHits(body);
                    if (hits.isEmpty()) {
                        hits = searchLocalMirror(index, safeQuery);
                    }
                    String state = circuitBreakerService.snapshot(cbName).state();
                    return new SearchResponse(index, safeQuery, "ELASTICSEARCH", state, hits.size(), hits);
                });

        return circuitBreakerService.executeProtected(cbName, esSearch, ex -> {
            List<ElasticBankingDocument> fallbackHits = searchLocalMirror(index, safeQuery);
            String state = circuitBreakerService.snapshot(cbName).state();
            return Mono.just(new SearchResponse(
                    index, safeQuery, "ELASTICSEARCH_CB_FALLBACK", state, fallbackHits.size(), fallbackHits));
        });
    }

    public List<ElasticBankingDocument> searchLocalMirror(String index, String queryText) {
        Map<String, ElasticBankingDocument> docs = localMirror.getOrDefault(index, Map.of());
        if (queryText == null || queryText.isBlank()) {
            return List.copyOf(docs.values());
        }
        String needle = queryText.toLowerCase(Locale.ROOT);
        List<ElasticBankingDocument> matches = new ArrayList<>();
        for (ElasticBankingDocument doc : docs.values()) {
            String haystack = String.join(" ",
                    nonNull(doc.id()), nonNull(doc.poc()), nonNull(doc.entityType()),
                    nonNull(doc.title()), nonNull(doc.content()), nonNull(doc.status()),
                    doc.attributes() != null ? doc.attributes().toString() : ""
            ).toLowerCase(Locale.ROOT);
            if (haystack.contains(needle)) {
                matches.add(doc);
            }
        }
        return matches;
    }

    @SuppressWarnings("unchecked")
    private List<ElasticBankingDocument> extractHits(Map<String, Object> body) {
        Object hitsWrapperObj = body.get("hits");
        if (!(hitsWrapperObj instanceof Map<?, ?> hitsWrapper)) {
            return List.of();
        }
        Object rawHitsObj = hitsWrapper.get("hits");
        if (!(rawHitsObj instanceof List<?> rawHits)) {
            return List.of();
        }
        List<ElasticBankingDocument> parsed = new ArrayList<>();
        for (Object item : rawHits) {
            if (!(item instanceof Map<?, ?> hitMap)) continue;
            Object srcObj = hitMap.get("_source");
            if (!(srcObj instanceof Map<?, ?> src)) continue;
            Map<String, Object> attrs = src.get("attributes") instanceof Map<?, ?> am
                    ? new LinkedHashMap<>((Map<String, Object>) am)
                    : Map.of();
            parsed.add(new ElasticBankingDocument(
                    asString(src.get("id")),
                    asString(src.get("poc")),
                    asString(src.get("entityType")),
                    asString(src.get("title")),
                    asString(src.get("content")),
                    asString(src.get("status")),
                    Instant.now(),
                    attrs
            ));
        }
        return parsed;
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    private static String asString(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
