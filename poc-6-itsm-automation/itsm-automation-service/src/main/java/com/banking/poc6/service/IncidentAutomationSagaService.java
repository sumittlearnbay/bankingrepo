package com.banking.poc6.service;

import com.banking.platform.saga.SagaModels.*;
import com.banking.platform.saga.SagaOrchestrator;
import com.banking.poc6.domain.ItsmDomain.*;
import jakarta.annotation.PostConstruct;
import org.apache.camel.ProducerTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class IncidentAutomationSagaService {

    public static final String SAGA_TYPE = "POC6_ITSM_AUTOMATION";
    private final SagaOrchestrator orchestrator;
    private final IncidentRepository incidentRepo;
    private final ProducerTemplate camel;

    public IncidentAutomationSagaService(
            SagaOrchestrator orchestrator, IncidentRepository incidentRepo, ProducerTemplate camel) {
        this.orchestrator = orchestrator;
        this.incidentRepo = incidentRepo;
        this.camel = camel;
    }

    @PostConstruct
    void init() {
        orchestrator.registerDefinition(new SagaDefinition(
                SAGA_TYPE,
                List.of(
                        new SagaStep("DETECT", ctx -> StepResult.ok("SIGNAL_DETECTED"), null),
                        new SagaStep("CLASSIFY", this::classify, null),
                        new SagaStep("CREATE_INCIDENT", this::createIncident, this::escalateManual),
                        new SagaStep("ASSIGN_TEAM", this::assignTeam, null),
                        new SagaStep("EXECUTE_RECOVERY", this::executeRecovery, null),
                        new SagaStep("VERIFY", this::verifyRecovery, null),
                        new SagaStep("CLOSE", this::closeIncident, null)
                ),
                RetryPolicy.defaultPolicy()
        ));
    }

    public SagaInstance handleAlert(String alertFingerprint, String signalType, boolean failVerification) {
        Map<String, Object> attrs = new ConcurrentHashMap<>();
        attrs.put("alertFingerprint", alertFingerprint);
        attrs.put("signalType", signalType);
        attrs.put("failVerification", failVerification);
        return orchestrator.startOrGet(SAGA_TYPE, alertFingerprint, signalType, attrs);
    }

    private StepResult classify(SagaContext ctx) {
        String sig = String.valueOf(ctx.attributes().get("signalType"));
        Severity sev = (sig.contains("HTTP_500") || sig.contains("DB_POOL_EXHAUSTION"))
                ? Severity.P1_CRITICAL
                : Severity.P2_HIGH;
        ctx.attributes().put("severity", sev);
        return StepResult.ok(sev.name());
    }

    private StepResult createIncident(SagaContext ctx) {
        String fingerprint = String.valueOf(ctx.attributes().get("alertFingerprint"));
        String sig = String.valueOf(ctx.attributes().get("signalType"));
        Severity sev = (Severity) ctx.attributes().get("severity");
        String snSysId = camel.requestBodyAndHeader(
                "direct:createServiceNowIncident", sig, "alertFingerprint", fingerprint, String.class);

        String incidentId = "INC-" + UUID.randomUUID().toString().substring(0, 8);
        ctx.attributes().put("incidentId", incidentId);
        IncidentTicket ticket = new IncidentTicket(incidentId, fingerprint, sig, sev);
        ticket.setServiceNowSysId(snSysId);
        incidentRepo.save(ticket);
        return StepResult.ok(incidentId + ":" + snSysId);
    }

    private void escalateManual(SagaContext ctx) {
        String id = (String) ctx.attributes().get("incidentId");
        if (id != null) {
            incidentRepo.findById(id).ifPresent(t -> {
                t.setStatus(IncidentStatus.ESCALATED_MANUAL);
                incidentRepo.save(t);
            });
        }
    }

    private StepResult assignTeam(SagaContext ctx) {
        String id = (String) ctx.attributes().get("incidentId");
        Severity sev = (Severity) ctx.attributes().get("severity");
        String team = sev == Severity.P1_CRITICAL ? "SRE_ONCALL_TIER1" : "PLATFORM_OPS_TIER2";
        incidentRepo.findById(id).ifPresent(t -> {
            t.setAssignedTeam(team);
            t.setStatus(IncidentStatus.ASSIGNED);
            incidentRepo.save(t);
        });
        return StepResult.ok(team);
    }

    private StepResult executeRecovery(SagaContext ctx) {
        String id = (String) ctx.attributes().get("incidentId");
        incidentRepo.findById(id).ifPresent(t -> {
            t.setStatus(IncidentStatus.RECOVERING);
            incidentRepo.save(t);
        });
        return StepResult.ok("AUTO_REMEDIATED");
    }

    private StepResult verifyRecovery(SagaContext ctx) {
        if (Boolean.TRUE.equals(ctx.attributes().get("failVerification"))) {
            return StepResult.terminalFailure("Health probe still returning 500");
        }
        return StepResult.ok("HEALTH_VERIFIED");
    }

    private StepResult closeIncident(SagaContext ctx) {
        String id = (String) ctx.attributes().get("incidentId");
        incidentRepo.findById(id).ifPresent(t -> {
            t.setStatus(IncidentStatus.CLOSED);
            incidentRepo.save(t);
        });
        return StepResult.ok("CLOSED");
    }
}
