package com.zurigeo.enforcement.cases;

import java.time.Instant;

import com.zurigeo.enforcement.alert.Alert;
import com.zurigeo.enforcement.common.ConflictException;
import com.zurigeo.enforcement.common.Domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A field investigation opened from an alert. ("Case" is a Java keyword, hence the name.) */
@Entity
@Table(name = "cases")
public class EnforcementCase {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "alert_id", unique = true)
    private Long alertId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Domain domain;

    @Column(nullable = false)
    private String title;

    private String region;
    private String district;
    private Double lat;
    private Double lon;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CaseStatus status = CaseStatus.REPORTED;

    private String assignee;
    private String notes;

    @Column(name = "created_by", nullable = false, updatable = false)
    private String createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = createdAt;

    @Version
    private long version;

    protected EnforcementCase() {}

    public static EnforcementCase fromAlert(Alert a, String title, String notes, String createdBy) {
        EnforcementCase c = new EnforcementCase();
        c.alertId = a.getId();
        c.domain = a.getDomain();
        c.title = title != null && !title.isBlank() ? title : a.getMessage();
        c.region = a.getRegion();
        c.district = a.getDistrict();
        c.lat = a.getLat();
        c.lon = a.getLon();
        c.notes = notes;
        c.createdBy = createdBy;
        return c;
    }

    /** Returns the previous status. */
    CaseStatus moveTo(CaseStatus target) {
        if (!status.canMoveTo(target)) {
            throw new ConflictException("Cannot move a case from " + status + " to " + target
                    + (status.isTerminal() ? " (case is " + status + ")" : "; allowed: " + status.next()));
        }
        CaseStatus from = status;
        status = target;
        updatedAt = Instant.now();
        return from;
    }

    void assignTo(String newAssignee) {
        if (status.isTerminal()) {
            throw new ConflictException("Cannot reassign a " + status + " case");
        }
        assignee = newAssignee;
        updatedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getAlertId() { return alertId; }
    public Domain getDomain() { return domain; }
    public String getTitle() { return title; }
    public String getRegion() { return region; }
    public String getDistrict() { return district; }
    public Double getLat() { return lat; }
    public Double getLon() { return lon; }
    public CaseStatus getStatus() { return status; }
    public String getAssignee() { return assignee; }
    public String getNotes() { return notes; }
    public String getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
}
