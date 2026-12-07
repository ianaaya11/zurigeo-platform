package com.zurigeo.enforcement.cases;

import java.time.Instant;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** One row of the append-only case audit log (also enforced by a database trigger). */
@Entity
@Immutable
@Table(name = "case_history")
public class CaseHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "case_id", nullable = false)
    private Long caseId;

    @Column(name = "event_type", nullable = false)
    private String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status")
    private CaseStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status")
    private CaseStatus toStatus;

    private String assignee;
    private String note;

    @Column(nullable = false)
    private String actor;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected CaseHistory() {}

    public CaseHistory(Long caseId, String eventType, CaseStatus fromStatus, CaseStatus toStatus, String assignee,
                       String note, String actor) {
        this.caseId = caseId;
        this.eventType = eventType;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.assignee = assignee;
        this.note = note;
        this.actor = actor;
    }

    public Long getId() { return id; }
    public Long getCaseId() { return caseId; }
    public String getEventType() { return eventType; }
    public CaseStatus getFromStatus() { return fromStatus; }
    public CaseStatus getToStatus() { return toStatus; }
    public String getAssignee() { return assignee; }
    public String getNote() { return note; }
    public String getActor() { return actor; }
    public Instant getCreatedAt() { return createdAt; }
}
