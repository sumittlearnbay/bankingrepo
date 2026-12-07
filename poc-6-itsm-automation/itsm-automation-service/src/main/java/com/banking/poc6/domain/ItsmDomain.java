package com.banking.poc6.domain;

import jakarta.persistence.*;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;

public final class ItsmDomain {

    private ItsmDomain() {}

    public enum Severity { P1_CRITICAL, P2_HIGH, P3_MEDIUM }
    public enum IncidentStatus { OPEN, ASSIGNED, RECOVERING, CLOSED, ESCALATED_MANUAL }

    @Entity @Table(name = "poc6_incidents")
    public static class IncidentTicket {
        @Id private String incidentId;
        private String alertFingerprint;
        private String signalType;
        @Enumerated(EnumType.STRING)
        private Severity severity;
        @Enumerated(EnumType.STRING)
        private IncidentStatus status;
        private String assignedTeam;
        private String serviceNowSysId;
        private Instant createdAt;
        @Version
        private Long version;

        public IncidentTicket() {}
        public IncidentTicket(String incidentId, String alertFingerprint, String signalType, Severity severity) {
            this.incidentId = incidentId;
            this.alertFingerprint = alertFingerprint;
            this.signalType = signalType;
            this.severity = severity;
            this.status = IncidentStatus.OPEN;
            this.createdAt = Instant.now();
        }
        public String getIncidentId() { return incidentId; }
        public Severity getSeverity() { return severity; }
        public Long getVersion() { return version; }
        public IncidentStatus getStatus() { return status; }
        public void setStatus(IncidentStatus status) { this.status = status; }
        public String getAssignedTeam() { return assignedTeam; }
        public void setAssignedTeam(String assignedTeam) { this.assignedTeam = assignedTeam; }
        public String getServiceNowSysId() { return serviceNowSysId; }
        public void setServiceNowSysId(String serviceNowSysId) { this.serviceNowSysId = serviceNowSysId; }
    }

    public interface IncidentRepository extends JpaRepository<IncidentTicket, String> {}
}
