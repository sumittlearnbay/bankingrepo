package com.banking.lab.springcore;

import jakarta.annotation.PostConstruct;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public final class TemplatesAndWebLab {

    private TemplatesAndWebLab() {}

    public record CreateQuoteRequest(@NotBlank String accountId, @Positive BigDecimal amount) {}
    public record QuoteResponse(String accountId, BigDecimal amount, String status) {}

    @Configuration
    public static class HttpClientsConfig {
        @Bean
        public RestTemplate labRestTemplate() {
            return new RestTemplate();
        }

        @Bean
        public RestClient.Builder labRestClientBuilder() {
            return RestClient.builder();
        }

        @Bean
        public WebClient.Builder labWebClientBuilder() {
            return WebClient.builder();
        }
    }

    @Service
    public static class JdbcAndTransactionTemplateService {
        private final JdbcTemplate jdbcTemplate;
        private final TransactionTemplate transactionTemplate;

        public JdbcAndTransactionTemplateService(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate) {
            this.jdbcTemplate = jdbcTemplate;
            this.transactionTemplate = transactionTemplate;
        }

        @PostConstruct
        void initSchema() {
            jdbcTemplate.execute("""
                    CREATE TABLE IF NOT EXISTS lab_quotes (
                        id VARCHAR(64) PRIMARY KEY,
                        account_id VARCHAR(64) NOT NULL,
                        amount DECIMAL(19, 2) NOT NULL
                    )
                    """);
        }

        public void saveQuoteInTransaction(String id, String accountId, BigDecimal amount, boolean failAfterInsert) {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.update(
                        "INSERT INTO lab_quotes (id, account_id, amount) VALUES (?, ?, ?)",
                        id, accountId, amount);
                if (failAfterInsert) {
                    status.setRollbackOnly();
                }
            });
        }

        public List<Map<String, Object>> findAll() {
            return jdbcTemplate.queryForList("SELECT id, account_id, amount FROM lab_quotes");
        }
    }

    @Service
    public static class MessagingAndCacheTemplatesFacade {
        private final RedisTemplate<Object, Object> redisTemplate;
        private final StringRedisTemplate stringRedisTemplate;
        private final KafkaTemplate<Object, Object> kafkaTemplate;

        public MessagingAndCacheTemplatesFacade(
                RedisTemplate<Object, Object> redisTemplate,
                StringRedisTemplate stringRedisTemplate,
                KafkaTemplate<Object, Object> kafkaTemplate) {
            this.redisTemplate = redisTemplate;
            this.stringRedisTemplate = stringRedisTemplate;
            this.kafkaTemplate = kafkaTemplate;
        }

        public boolean hasAllTemplatesWired() {
            return redisTemplate != null && stringRedisTemplate != null && kafkaTemplate != null;
        }
    }

    @RestController
    @RequestMapping("/api/lab/quotes")
    public static class QuoteController {
        @PostMapping
        public QuoteResponse create(@Valid @RequestBody CreateQuoteRequest request) {
            return new QuoteResponse(request.accountId(), request.amount(), "QUOTED");
        }

        @GetMapping("/{accountId}")
        public QuoteResponse get(@PathVariable String accountId) {
            return new QuoteResponse(accountId, new BigDecimal("100.00"), "ACTIVE");
        }
    }

    @RestControllerAdvice
    public static class GlobalLabExceptionHandler {
        @ExceptionHandler(MethodArgumentNotValidException.class)
        public ProblemDetail handleValidation(MethodArgumentNotValidException ex) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, "Validation failed");
            pd.setProperty("errorCount", ex.getBindingResult().getErrorCount());
            return pd;
        }
    }
}
