package com.zurigeo.enforcement.alert;

import java.time.Instant;

import com.zurigeo.enforcement.common.ConflictException;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.zone.Zone;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

/** A deduplicated hotspot: every detection of the same type in the same grid cell lands on one alert. */
@Entity
@Table(name = "alerts")
public class Alert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "alert_key", nullable = false, unique = true)
    private String alertKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Domain domain;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Severity severity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertStatus status = AlertStatus.OPEN;

    private String region;
    private String district;
    private Double lat;
    private Double lon;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "zone_id")
    private Zone zone;

    @Column(nullable = false)
    private String message;

    @Column(nullable = false)
    private int occurrences = 1;

    @Column(name = "first_seen", nullable = false)
    private Instant firstSeen;

    @Column(name = "last_seen", nullable = false)
    private Instant lastSeen;

    @Version
    private long version;

    protected Alert() {}

    public Alert(String alertKey, AlertType type, Severity severity, String region, String district,
                 Double lat, Double lon, Zone zone, String message, Instant seenAt) {
        this.alertKey = alertKey;
        this.type = type;
        this.domain = type.domain();
        this.severity = severity;
        this.region = region;
        this.district = district;
        this.lat = lat;
        this.lon = lon;
        this.zone = zone;
        this.message = message;
        this.firstSeen = seenAt;
        this.lastSeen = seenAt;
    }

    /** A repeat detection hit this hotspot. Returns true if severity went up. */
    boolean recordOccurrence(Instant seenAt, Severity incoming, int escalateAfter) {
        occurrences++;
        if (seenAt.isAfter(lastSeen)) {
            lastSeen = seenAt;
        }
        Severity before = severity;
        if (incoming.compareTo(severity) > 0) {
            severity = incoming;                       // a worse detection lifts the alert
        }
        if (occurrences >= escalateAfter && severity != Severity.HIGH) {
            severity = severity.next();                // persistent activity escalates
        }
        return severity != before;
    }

    /** Applies a manual action, enforcing the allowed transitions. Returns the previous status. */
    AlertStatus apply(AlertActionType action) {
        if (!action.allowedFrom(status)) {
            throw new ConflictException("Cannot " + action + " an alert that is " + status);
        }
        AlertStatus from = status;
        status = action.target();
        return from;
    }

    /** New activity on a resolved hotspot puts it back in the queue. Returns true if it was reopened. */
    boolean reopenOnActivity() {
        if (status == AlertStatus.RESOLVED) {
            status = AlertStatus.OPEN;
            return true;
        }
        return false;
    }

    public Long getId() { return id; }
    public String getAlertKey() { return alertKey; }
    public Domain getDomain() { return domain; }
    public AlertType getType() { return type; }
    public Severity getSeverity() { return severity; }
    public AlertStatus getStatus() { return status; }
    public String getRegion() { return region; }
    public String getDistrict() { return district; }
    public Double getLat() { return lat; }
    public Double getLon() { return lon; }
    public Zone getZone() { return zone; }
    public String getMessage() { return message; }
    public int getOccurrences() { return occurrences; }
    public Instant getFirstSeen() { return firstSeen; }
    public Instant getLastSeen() { return lastSeen; }
    public long getVersion() { return version; }
}
