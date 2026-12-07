package com.zurigeo.enforcement.zone;

import java.time.Instant;
import java.time.LocalDate;

import org.locationtech.jts.geom.MultiPolygon;

import com.zurigeo.enforcement.common.Domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A legal boundary used for screening: a mining licence, the EEZ, the IEZ, an MPA or a closed season.
 * The domain is derived from the type, so a zone can never be filed under the wrong domain.
 */
@Entity
@Table(name = "zones")
public class Zone {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Business identifier, e.g. a licence number or "GH-IEZ". */
    @Column(nullable = false, unique = true)
    private String code;

    @Column(nullable = false)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Domain domain;

    @Enumerated(EnumType.STRING)
    @Column(name = "zone_type", nullable = false)
    private ZoneType type;

    /** Permit holder (required for mining licences). */
    private String holder;

    /** Sub-classification, e.g. SMALL_SCALE / LARGE_SCALE for licences, a gear class for closures. */
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ZoneStatus status;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    @Column(name = "valid_to")
    private LocalDate validTo;

    @Column(nullable = false, columnDefinition = "geometry(MultiPolygon,4326)")
    private MultiPolygon geometry;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    protected Zone() {}

    public Zone(String code, String name, ZoneType type, String holder, String category, ZoneStatus status,
                LocalDate validFrom, LocalDate validTo, MultiPolygon geometry) {
        if (validTo != null && validTo.isBefore(validFrom)) {
            throw new IllegalArgumentException("validTo is before validFrom");
        }
        if (type == ZoneType.MINING_LICENCE && (holder == null || holder.isBlank())) {
            throw new IllegalArgumentException("a mining licence needs a holder");
        }
        if (type == ZoneType.CLOSED_SEASON && validTo == null) {
            throw new IllegalArgumentException("a closed season needs an end date (validTo)");
        }
        this.code = code;
        this.name = name;
        this.type = type;
        this.domain = type.domain();
        this.holder = holder;
        this.category = category;
        this.status = status;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.geometry = geometry;
    }

    /**
     * Was this zone in force at any point during the imagery window? Judged on the window, not today:
     * a licence that expired last month still covers ground mined while it was live.
     */
    public boolean inForceDuring(LocalDate windowStart, LocalDate windowEnd) {
        if (status == ZoneStatus.REVOKED || status == ZoneStatus.SUSPENDED) {
            return false;
        }
        boolean startedInTime = !validFrom.isAfter(windowEnd);
        boolean notEndedBeforeWindow = validTo == null || !validTo.isBefore(windowStart);
        return startedInTime && notEndedBeforeWindow;
    }

    public Long getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public Domain getDomain() { return domain; }
    public ZoneType getType() { return type; }
    public String getHolder() { return holder; }
    public String getCategory() { return category; }
    public ZoneStatus getStatus() { return status; }
    public LocalDate getValidFrom() { return validFrom; }
    public LocalDate getValidTo() { return validTo; }
    public MultiPolygon getGeometry() { return geometry; }
    public Instant getCreatedAt() { return createdAt; }
}
