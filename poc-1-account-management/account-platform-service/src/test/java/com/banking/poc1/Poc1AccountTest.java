package com.banking.poc1;

import com.banking.platform.saga.SagaModels.SagaInstance;
import com.banking.platform.saga.SagaModels.SagaStatus;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.platform.saga.SagaRepositories.SagaStateRepository;
import com.banking.poc1.domain.AccountDomain.*;
import com.banking.poc1.grpc.AccountGrpcServiceImpl;
import com.banking.poc1.grpc.proto.*;
import com.banking.platform.saga.ReactiveOperatorsSupport;
import com.banking.poc1.reactive.AccountFluxRepository;
import com.banking.poc1.reactive.ReactiveAccountKycService;
import org.reactivestreams.Publisher;
import reactor.core.publisher.Flux;
import com.banking.poc1.service.OnboardingSagaService;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.graphql.ExecutionGraphQlService;
import org.springframework.graphql.test.tester.ExecutionGraphQlServiceTester;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:poc1db;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.grpc.server.port=0"
})
@AutoConfigureMockMvc
class Poc1AccountTest {

    @TestConfiguration
    static class MockJwtConfig {
        @Bean
        JwtDecoder jwtDecoder() {
            return token -> Jwt.withTokenValue(token).header("alg", "RS256").subject("alice").build();
        }
    }

    @Autowired private OnboardingSagaService onboardingService;
    @Autowired private AccountRepository accountRepo;
    @Autowired private CustomerRepository customerRepo;
    @Autowired private SagaStateRepository sagaRepo;
    @Autowired private SagaOrchestrator orchestrator;
    @Autowired private MockMvc mockMvc;
    @Autowired private AccountGrpcServiceImpl grpcService;
    @Autowired private ExecutionGraphQlService graphQlService;
    @Autowired private ReactiveAccountKycService reactiveKyc;
    @Autowired private AccountFluxRepository accountFluxRepo;

    @Test
    void verifiesOnboardingSagaCompensationIdempotencyAndConcurrentUpdates() throws Exception {
        // 1. Happy path + idempotency
        SagaInstance ok = onboardingService.onboard("poc1-idem-1", "Alice Smith", "alice@bank.local", new BigDecimal("500.00"), false);
        assertEquals(SagaStatus.COMPLETED, ok.getStatus());
        SagaInstance dup = onboardingService.onboard("poc1-idem-1", "Alice Smith", "alice@bank.local", new BigDecimal("500.00"), false);
        assertEquals(ok.getSagaId(), dup.getSagaId());

        // 2. Concurrent balance updates using Virtual Threads + ReentrantLock
        String aliceCustId = customerRepo.findByEmail("alice@bank.local").orElseThrow().getCustomerId();
        String accountId = accountRepo.findByCustomerId(aliceCustId).orElseThrow().getAccountId();
        int threads = 25;
        CountDownLatch latch = new CountDownLatch(threads);
        try (var exec = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < threads; i++) {
                exec.submit(() -> {
                    try {
                        onboardingService.adjustBalanceSafely(accountId, new BigDecimal("10.00"));
                    } finally {
                        latch.countDown();
                    }
                });
            }
            latch.await();
        }
        assertEquals(new BigDecimal("750.00"), accountRepo.findById(accountId).orElseThrow().getBalance());

        // 3. Failure compensation
        SagaInstance comp = onboardingService.onboard("poc1-idem-fail", "Bob Jones", "bob@bank.local", new BigDecimal("100.00"), true);
        assertEquals(SagaStatus.COMPENSATED, comp.getStatus());
        assertTrue(accountRepo.findAll().stream().anyMatch(a -> a.getStatus() == AccountStatus.CANCELLED_MANUAL_REVIEW));

        // 4. Restart recovery
        SagaInstance interrupted = SagaInstance.startNew(OnboardingSagaService.SAGA_TYPE, "poc1-recover-1", "carl@bank.local");
        interrupted.setStatus(SagaStatus.IN_PROGRESS);
        interrupted.setCurrentStepIndex(3);
        sagaRepo.save(interrupted);
        assertEquals(1, orchestrator.recoverInterruptedSagas(Map.of("accountId", accountId)));
        assertEquals(SagaStatus.COMPLETED, sagaRepo.findById(interrupted.getSagaId()).orElseThrow().getStatus());

        // 5. Security REST check
        mockMvc.perform(post("/api/v1/onboarding")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"rest-1\",\"fullName\":\"Eva\",\"email\":\"eva@bank.local\",\"initialDeposit\":200,\"simulateFailure\":false}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/onboarding")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"rest-1\",\"fullName\":\"Eva\",\"email\":\"eva@bank.local\",\"initialDeposit\":200,\"simulateFailure\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void verifiesGrpcGraphQlAndWebFluxWebClient() throws Exception {
        // 1. gRPC In-Process Server & BlockingStub
        String serverName = "poc1-inproc-" + UUID.randomUUID();
        Server server = InProcessServerBuilder.forName(serverName).directExecutor().addService(grpcService).build().start();
        ManagedChannel channel = InProcessChannelBuilder.forName(serverName).directExecutor().build();
        try {
            var stub = AccountGrpcServiceGrpc.newBlockingStub(channel);
            GrpcAccountReply reply = stub.onboardAccount(GrpcOnboardRequest.newBuilder()
                    .setIdempotencyKey("grpc-poc1-1")
                    .setFullName("Grace Hopper")
                    .setEmail("grace@bank.local")
                    .setInitialDeposit("300.00")
                    .build());
            assertEquals("COMPLETED", reply.getStatus());
        } finally {
            channel.shutdownNow();
            server.shutdownNow();
        }

        // 2. GraphQL Mutation & Query
        var gqlTester = ExecutionGraphQlServiceTester.builder(graphQlService).build();
        gqlTester.document("mutation { onboardCustomer(idempotencyKey:\"gql-1\", fullName:\"Ada\", email:\"ada@bank.local\", initialDeposit:\"400\") { status } }")
                .execute()
                .path("onboardCustomer.status").entity(String.class).isEqualTo("COMPLETED");
        gqlTester.document("query { accounts { accountId status } }")
                .execute()
                .path("accounts[0].status").hasValue();

        // 3. WebFlux + WebClient
        ExchangeFunction stubOk = req -> Mono.just(ClientResponse.create(HttpStatus.OK)
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .body("{\"email\":\"ada@bank.local\",\"decision\":\"VERIFIED\",\"provider\":\"KYC_WEBCLIENT\"}")
                .build());
        StepVerifier.create(reactiveKyc.verifyKycWithWebClient("ada@bank.local", stubOk))
                .assertNext(res -> assertEquals("VERIFIED", res.decision()))
                .verifyComplete();

        ExchangeFunction stubDown = req -> Mono.error(new RuntimeException("Bureau timeout"));
        StepVerifier.create(reactiveKyc.verifyKycWithWebClient("sanctioned@bank.local", stubDown))
                .assertNext(res -> assertEquals("REJECTED", res.decision()))
                .verifyComplete();

        // 4. JpaFluxRepository + full Mono/Flux/Publisher.subscribe pipeline
        StepVerifier.create(accountFluxRepo.saveAllFlux(Flux.just(
                new BankAccountEntity("ACC-FLUX-1", "C-F1", "USD", new BigDecimal("100.00")),
                new BankAccountEntity("ACC-FLUX-2", "C-F2", "USD", new BigDecimal("200.00"))
        ))).expectNextCount(2).verifyComplete();

        StepVerifier.create(reactiveKyc.executeReactiveAccountPipeline("ACC-FLUX-1", stubOk))
                .assertNext(res -> {
                    assertEquals("POC1-ACCOUNT", res.domain());
                    assertTrue(res.monoZipSummary().contains("ACC-FLUX-1"));
                    assertFalse(res.concatSequence().isEmpty());
                    assertEquals(2, res.mergeResults().size());
                    assertEquals(3, res.zippedPairs().size());
                    assertEquals(2, res.bufferedBatches().size());
                    assertEquals(10, res.reducedScore());
                    assertTrue(res.repositoryFluxCount() >= 2);
                    assertEquals(res.concatSequence(), res.publisherSubscribedItems());
                })
                .verifyComplete();

        Publisher<BankAccountEntity> accPub = accountFluxRepo.findAllFlux();
        assertTrue(ReactiveOperatorsSupport.subscribeWithBackpressure(accPub, 1).size() >= 2);

        // 5. Elasticsearch index & search + Resilience4j CircuitBreaker snapshot
        StepVerifier.create(reactiveKyc.indexAccountToElastic("ACC-FLUX-1", "C-F1", "ACTIVE", null))
                .assertNext(doc -> assertEquals("ACC-FLUX-1", doc.id()))
                .verifyComplete();
        StepVerifier.create(reactiveKyc.searchAccounts("ACC-FLUX-1", null))
                .assertNext(sr -> assertTrue(sr.totalHits() >= 1))
                .verifyComplete();
        assertNotNull(reactiveKyc.circuitBreakerStatus().state());
    }

    @Test
    void verifiesValidationProblemDetailOptimisticLockPaginationAndKycUpload() throws Exception {
        // 1. Validation ProblemDetail with fieldErrors + traceId (Q11, Q12)
        mockMvc.perform(post("/api/v1/onboarding")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idempotencyKey\":\"\",\"fullName\":\"\",\"email\":\"not-an-email\",\"initialDeposit\":-5,\"simulateFailure\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Request validation failed"))
                .andExpect(jsonPath("$.fieldErrors.email").exists())
                .andExpect(jsonPath("$.traceId").exists());

        // 2. JPA @Version optimistic locking -> 200 then 409 Conflict (Q6)
        BankAccountEntity acc = accountRepo.save(new BankAccountEntity("ACC-VER-1", "CUST-V1", "USD", new BigDecimal("100.00")));
        long initialVer = acc.getVersion() != null ? acc.getVersion() : 0L;

        mockMvc.perform(put("/api/v1/onboarding/accounts/ACC-VER-1/versioned")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":" + initialVer + ",\"newBalance\":250.00}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(250.00))
                .andExpect(jsonPath("$.version").value(initialVer + 1));

        mockMvc.perform(put("/api/v1/onboarding/accounts/ACC-VER-1/versioned")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OPERATOR")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":" + initialVer + ",\"newBalance\":999.00}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Concurrent update conflict"))
                .andExpect(jsonPath("$.traceId").exists());

        // 3. Pagination endpoint (Q5, Q17)
        mockMvc.perform(get("/api/v1/onboarding/accounts/page?page=0&size=2")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.totalElements").isNumber());

        // 4. Multipart KYC magic-byte verification (Q16)
        MockMultipartFile validPdf = new MockMultipartFile(
                "file", "passport.pdf", "application/pdf",
                new byte[]{0x25, 0x50, 0x44, 0x46, 0x2D, 0x31, 0x2E, 0x37});
        mockMvc.perform(multipart("/api/v1/onboarding/kyc-documents")
                        .file(validPdf)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.detectedType").value("application/pdf"))
                .andExpect(jsonPath("$.originalFilename").value("passport.pdf"));

        MockMultipartFile badExe = new MockMultipartFile(
                "file", "payload.pdf", "application/pdf",
                new byte[]{0x4D, 0x5A, 0x00, 0x01});
        mockMvc.perform(multipart("/api/v1/onboarding/kyc-documents")
                        .file(badExe)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid request parameter"));
    }
}
