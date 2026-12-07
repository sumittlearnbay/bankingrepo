package com.banking.poc4.batch;

import com.banking.platform.search.BankingElasticSearchService;
import com.banking.platform.search.ElasticBankingDocument;
import com.banking.poc4.cloud.Poc4AwsCloudService;
import com.banking.poc4.domain.SettlementDomain.SettlementRecord;
import com.banking.poc4.domain.SettlementDomain.SettlementRepo;
import com.banking.poc4.reactive.ReactiveSettlementNotifierService;
import com.banking.poc4.service.SettlementSagaService;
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

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/**
 * Spring Batch 6 Job for POC 4 Settlement Platform:
 * Step 1 (Chunk):   Read SettlementRecords -> transform to ElasticBankingDocument -> index to Elasticsearch (poc4-settlements) & emit SSE event.
 * Step 2 (Tasklet): Run financial reconciliation & invoke AWS Lambda clearing notification from AWS EC2 host.
 */
@Configuration
public class SettlementClearingBatchConfig {

    @Bean
    @StepScope
    public ListItemReader<SettlementRecord> settlementBatchReader(SettlementRepo settlementRepo) {
        return new ListItemReader<>(settlementRepo.findAll());
    }

    @Bean
    public ItemProcessor<SettlementRecord, ElasticBankingDocument> settlementElasticProcessor() {
        return rec -> new ElasticBankingDocument(
                rec.getSettlementId(),
                "POC4",
                "SETTLEMENT_BATCH_CLEARING",
                "Settlement " + rec.getSettlementId() + " (" + rec.getState() + ")",
                "Clearing batch amount=" + rec.getAmount() + " state=" + rec.getState(),
                rec.getState().name(),
                Instant.now(),
                Map.of(
                        "amount", rec.getAmount() != null ? rec.getAmount().toPlainString() : "0",
                        "batchCleared", true
                )
        );
    }

    @Bean
    public ItemWriter<ElasticBankingDocument> settlementElasticBatchWriter(
            BankingElasticSearchService elasticSearchService,
            ReactiveSettlementNotifierService reactiveNotifier) {
        return chunk -> {
            for (ElasticBankingDocument doc : chunk.getItems()) {
                elasticSearchService.indexDocument(ReactiveSettlementNotifierService.INDEX_NAME, doc, null)
                        .block(Duration.ofSeconds(2));
                String amount = String.valueOf(doc.attributes().getOrDefault("amount", "0"));
                reactiveNotifier.emitSettlementEvent(doc.id(), amount, "BATCH_CLEARED_ELASTIC");
            }
        };
    }

    @Bean
    public Step settlementElasticIndexChunkStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            ItemReader<SettlementRecord> settlementBatchReader,
            ItemProcessor<SettlementRecord, ElasticBankingDocument> settlementElasticProcessor,
            ItemWriter<ElasticBankingDocument> settlementElasticBatchWriter) {
        return new StepBuilder("settlementElasticIndexChunkStep", jobRepository)
                .<SettlementRecord, ElasticBankingDocument>chunk(5, transactionManager)
                .reader(settlementBatchReader)
                .processor(settlementElasticProcessor)
                .writer(settlementElasticBatchWriter)
                .build();
    }

    @Bean
    public Step settlementReconcileAndLambdaStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            SettlementSagaService settlementSagaService,
            SettlementRepo settlementRepo,
            Poc4AwsCloudService cloudService) {
        Tasklet tasklet = (contribution, chunkContext) -> {
            var jobExec = chunkContext.getStepContext().getStepExecution().getJobExecution();
            var recon = settlementSagaService.runFinancialReconciliation();
            int count = (int) settlementRepo.count();
            String batchId = "POC4-BATCH-" + jobExec.getId();
            var lambdaRes = cloudService.invokeSettlementClearingLambda(batchId, count, null)
                    .block(Duration.ofSeconds(2));
            jobExec.getExecutionContext().putInt("indexedSettlementsCount", count);
            jobExec.getExecutionContext().putString("reconciliationBalanced", String.valueOf(recon.balanced()));
            jobExec.getExecutionContext().putString("totalSettled", recon.totalSettled().toPlainString());
            if (lambdaRes != null) {
                jobExec.getExecutionContext().putString("lambdaStatus", lambdaRes.status());
                jobExec.getExecutionContext().putString("lambdaRequestId", lambdaRes.awsRequestId());
            }
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("settlementReconcileAndLambdaStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    @Bean
    public Job settlementClearingJob(
            JobRepository jobRepository,
            Step settlementElasticIndexChunkStep,
            Step settlementReconcileAndLambdaStep) {
        return new JobBuilder("settlementClearingJob", jobRepository)
                .start(settlementElasticIndexChunkStep)
                .next(settlementReconcileAndLambdaStep)
                .build();
    }
}
