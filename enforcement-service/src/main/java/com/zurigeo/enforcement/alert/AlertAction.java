package com.zurigeo.enforcement.alert;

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

/** One row of the append-only alert audit log (also enforced by a database trigger). */
@Entity
@Immutable
@Table(name = "alert_actions")
public class AlertAction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "alert_id", nullable = false)
    private Long alertId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertActionType action;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status")
    private AlertStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false)
    private AlertStatus toStatus;

    private String note;

    @Column(nullable = false)
    private String actor;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();

    protected AlertAction() {}

    public AlertAction(Long alertId, AlertActionType action, AlertStatus fromStatus, AlertStatus toStatus,
                       String note, String actor) {
        this.alertId = alertId;
        this.action = action;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.note = note;
        this.actor = actor;
    }

    public Long getId() { return id; }
    public Long getAlertId() { return alertId; }
    public AlertActionType getAction() { return action; }
    public AlertStatus getFromStatus() { return fromStatus; }
    public AlertStatus getToStatus() { return toStatus; }
    public String getNote() { return note; }
    public String getActor() { return actor; }
    public Instant getCreatedAt() { return createdAt; }
}
