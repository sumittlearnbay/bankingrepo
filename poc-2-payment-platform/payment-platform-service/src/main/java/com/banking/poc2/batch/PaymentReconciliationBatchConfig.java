package com.banking.poc2.batch;

import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.ElasticBankingDocument;
import com.banking.poc2.cloud.Poc2AwsCloudService;
import com.banking.poc2.domain.PaymentDomain.PaymentOrder;
import com.banking.poc2.domain.PaymentDomain.PaymentOrderRepository;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService;
import com.banking.poc2.reactive.ReactivePaymentClientAndStreamService.PaymentStreamEvent;
import com.banking.poc2.service.PaymentSagaService;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.item.ItemProcessor;
import org.springframework.batch.infrastructure.item.ItemReader;
import org.springframework.batch.infrastructure.item.ItemWriter;
import org.springframework.batch.infrastructure.item.support.ListItemReader;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Spring Batch 6 Job for POC 2 Payment Platform:
 * Step 1 (Tasklet): Relay pending transactional outbox events.
 * Step 2 (Chunk):   Read PaymentOrders -> transform to ElasticBankingDocument -> index to Elasticsearch (poc2-payments) & emit SSE event.
 * Step 3 (Tasklet): Invoke AWS Lambda Function URL (protected by Resilience4j Circuit Breaker) from AWS EC2 host.
 */
@Configuration
public class PaymentReconciliationBatchConfig {

    @Bean
    public Step paymentOutboxRelayStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            PaymentSagaService paymentSagaService) {
        Tasklet tasklet = (contribution, chunkContext) -> {
            int relayed = paymentSagaService.relayPendingOutbox();
            chunkContext.getStepContext().getStepExecution().getJobExecution()
                    .getExecutionContext().putInt("outboxRelayedCount", relayed);
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("paymentOutboxRelayStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    public ListItemReader<PaymentOrder> paymentOrderBatchReader(PaymentOrderRepository paymentRepo) {
        return new ListItemReader<>(paymentRepo.findAll());
    }

    @Bean
    public ItemProcessor<PaymentOrder, ElasticBankingDocument> paymentElasticProcessor() {
        return order -> new ElasticBankingDocument(
                order.getPaymentId(),
                "POC2",
                "PAYMENT_BATCH_RECON",
                "Payment " + order.getPaymentId() + " (" + order.getStatus() + ")",
                order.getSenderAccount() + " -> " + order.getReceiverAccount() + " amount=" + order.getAmount(),
                order.getStatus().name(),
                Instant.now(),
                Map.of(
                        "sender", String.valueOf(order.getSenderAccount()),
                        "receiver", String.valueOf(order.getReceiverAccount()),
                        "amount", order.getAmount() != null ? order.getAmount().toPlainString() : "0",
                        "batchIndexed", true
                )
        );
    }

    @Bean
    public ItemWriter<ElasticBankingDocument> paymentElasticBatchWriter(
            BankingElasticSearchService elasticSearchService,
            ReactivePaymentClientAndStreamService reactiveClient) {
        return chunk -> {
            for (ElasticBankingDocument doc : chunk.getItems()) {
                elasticSearchService.indexDocument(ReactivePaymentClientAndStreamService.INDEX_NAME, doc, null)
                        .block(Duration.ofSeconds(2));
                String sender = String.valueOf(doc.attributes().getOrDefault("sender", "UNKNOWN"));
                String receiver = String.valueOf(doc.attributes().getOrDefault("receiver", "UNKNOWN"));
                BigDecimal amount = new BigDecimal(String.valueOf(doc.attributes().getOrDefault("amount", "0")));
                reactiveClient.emitPaymentEvent(new PaymentStreamEvent(
                        doc.id(), sender, receiver, amount, "BATCH_ELASTIC_INDEXED", Instant.now()));
            }
        };
    }

    @Bean
    public Step paymentElasticIndexChunkStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            ItemReader<PaymentOrder> paymentOrderBatchReader,
            ItemProcessor<PaymentOrder, ElasticBankingDocument> paymentElasticProcessor,
            ItemWriter<ElasticBankingDocument> paymentElasticBatchWriter) {
        return new StepBuilder("paymentElasticIndexChunkStep", jobRepository)
                .<PaymentOrder, ElasticBankingDocument>chunk(5, transactionManager)
                .reader(paymentOrderBatchReader)
                .processor(paymentElasticProcessor)
                .writer(paymentElasticBatchWriter)
                .build();
    }

    @Bean
    public Step paymentAwsLambdaNotifyStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            Poc2AwsCloudService cloudService,
            PaymentOrderRepository paymentRepo) {
        Tasklet tasklet = (contribution, chunkContext) -> {
            var jobExec = chunkContext.getStepContext().getStepExecution().getJobExecution();
            int totalIndexed = (int) paymentRepo.count();
            String batchId = "POC2-BATCH-" + jobExec.getId();
            var lambdaRes = cloudService.invokePaymentReconciliationLambda(batchId, totalIndexed, null)
                    .block(Duration.ofSeconds(2));
            jobExec.getExecutionContext().putInt("indexedPaymentsCount", totalIndexed);
            if (lambdaRes != null) {
                jobExec.getExecutionContext().putString("lambdaStatus", lambdaRes.status());
                jobExec.getExecutionContext().putString("lambdaRequestId", lambdaRes.awsRequestId());
                jobExec.getExecutionContext().putString("lambdaFallbackUsed", String.valueOf(lambdaRes.fallbackUsed()));
            }
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("paymentAwsLambdaNotifyStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    @Bean
    public Job paymentReconciliationJob(
            JobRepository jobRepository,
            Step paymentOutboxRelayStep,
            Step paymentElasticIndexChunkStep,
            Step paymentAwsLambdaNotifyStep) {
        return new JobBuilder("paymentReconciliationJob", jobRepository)
                .start(paymentOutboxRelayStep)
                .next(paymentElasticIndexChunkStep)
                .next(paymentAwsLambdaNotifyStep)
                .build();
    }
}
