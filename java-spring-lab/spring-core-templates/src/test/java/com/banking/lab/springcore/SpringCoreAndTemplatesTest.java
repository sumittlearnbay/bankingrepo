package com.banking.lab.springcore;

import com.banking.lab.springcore.CoreInternalsDemo.*;
import com.banking.lab.springcore.TemplatesAndWebLab.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
class SpringCoreAndTemplatesTest {

    @LocalServerPort
    private int port;

    @Autowired private LifecycleTrackerBean lifecycleTracker;
    @Autowired private ObjectProvider<PrototypeRequestToken> prototypeProvider;
    @Autowired private ComplianceEngine complianceEngine;
    @Autowired private String conditionalFeatureBanner;
    @Autowired private AuditedActionService auditedActionService;
    @Autowired private AuditTimedAspect auditTimedAspect;
    @Autowired private DomainEventListener eventListener;
    @Autowired private JdbcAndTransactionTemplateService jdbcTxService;
    @Autowired private MessagingAndCacheTemplatesFacade templatesFacade;
    @Autowired private RestTemplate restTemplate;
    @Autowired private RestClient.Builder restClientBuilder;
    @Autowired private WebClient.Builder webClientBuilder;
    @Autowired private MockMvc mockMvc;

    @Test
    void verifiesCoreLifecycleScopesProfilesPropertiesAopAndEvents() {
        assertTrue(lifecycleTracker.getEvents().contains("PostConstruct"));

        var p1 = prototypeProvider.getObject();
        var p2 = prototypeProvider.getObject();
        assertNotEquals(p1.getTokenId(), p2.getTokenId());

        assertEquals("SANDBOX_COMPLIANCE", complianceEngine.mode());
        assertEquals("FEATURE_ON:USD:retries=3", conditionalFeatureBanner);

        assertEquals("DONE:ACT-1", auditedActionService.executeAction("ACT-1"));
        assertTrue(auditTimedAspect.getInterceptedMethods().contains("executeAction"));
        assertTrue(eventListener.getImmediateEvents().stream().anyMatch(e -> e.actionId().equals("ACT-1")));
        assertTrue(eventListener.getAfterCommitEvents().stream().anyMatch(e -> e.actionId().equals("ACT-1")));
    }

    @Test
    void verifiesJdbcAndTransactionTemplateCommitAndRollback() {
        jdbcTxService.saveQuoteInTransaction("Q-OK", "ACC-1", new BigDecimal("250.00"), false);
        jdbcTxService.saveQuoteInTransaction("Q-FAIL", "ACC-2", new BigDecimal("999.00"), true);

        var rows = jdbcTxService.findAll();
        assertTrue(rows.stream().anyMatch(r -> "Q-OK".equals(r.get("ID"))));
        assertFalse(rows.stream().anyMatch(r -> "Q-FAIL".equals(r.get("ID"))));
    }

    @Test
    void verifiesRestTemplateRestClientWebClientAndTemplatesWiring() {
        assertTrue(templatesFacade.hasAllTemplatesWired());
        String baseUrl = "http://localhost:" + port + "/api/lab/quotes/ACC-77";

        QuoteResponse viaRestTemplate = restTemplate.getForObject(baseUrl, QuoteResponse.class);
        assertNotNull(viaRestTemplate);
        assertEquals("ACC-77", viaRestTemplate.accountId());

        QuoteResponse viaRestClient = restClientBuilder.build()
                .get().uri(baseUrl).retrieve().body(QuoteResponse.class);
        assertNotNull(viaRestClient);
        assertEquals("ACTIVE", viaRestClient.status());

        QuoteResponse viaWebClient = webClientBuilder.build()
                .get().uri(baseUrl).retrieve().bodyToMono(QuoteResponse.class).block();
        assertNotNull(viaWebClient);
        assertEquals(new BigDecimal("100.00"), viaWebClient.amount());
    }

    @Test
    void verifiesValidationAndControllerAdvice() throws Exception {
        mockMvc.perform(post("/api/lab/quotes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"\",\"amount\":-10}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Validation failed"))
                .andExpect(jsonPath("$.errorCount").value(2));
    }
}


