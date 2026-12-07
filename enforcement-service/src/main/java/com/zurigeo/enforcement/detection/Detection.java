package com.zurigeo.enforcement.detection;

import java.time.Instant;
import java.time.LocalDate;

import org.locationtech.jts.geom.Point;

import com.zurigeo.enforcement.alert.Alert;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.common.Geo;
import com.zurigeo.enforcement.zone.Zone;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.VesselInfo;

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

/** A received detection and the verdict screening gave it. Never updated after insert. */
@Entity
@Table(name = "detections")
public class Detection {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "detection_id", nullable = false, unique = true, updatable = false)
    private String detectionId;

    @Column(name = "sweep_id")
    private String sweepId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Domain domain;

    @Column(name = "detected_at", nullable = false)
    private Instant detectedAt;

    @Column(name = "imagery_start", nullable = false)
    private LocalDate imageryStart;

    @Column(name = "imagery_end", nullable = false)
    private LocalDate imageryEnd;

    @Column(nullable = false, columnDefinition = "geometry(Point,4326)")
    private Point location;

    @Column(name = "area_km2", nullable = false)
    private double areaKm2;

    private String region;
    private String district;

    @Column(nullable = false)
    private String kind;

    @Column(nullable = false)
    private double confidence;

    private String mmsi;

    @Column(name = "ais_matched")
    private Boolean aisMatched;

    @Column(name = "vessel_length_m")
    private Double vesselLengthM;

    @Column(name = "vessel_licensed")
    private Boolean vesselLicensed;

    @Column(name = "vessel_source")
    private String vesselSource;

    @Column(name = "ship_type")
    private Integer shipType;

    @Column(name = "speed_knots")
    private Double speedKnots;

    @Column(name = "loiter_minutes")
    private Integer loiterMinutes;

    @Column(name = "track_pattern")
    private String trackPattern;

    @Column(name = "partner_mmsi")
    private String partnerMmsi;

    @Column(name = "partner_ship_type")
    private Integer partnerShipType;

    @Column(name = "small_craft_alongside")
    private Integer smallCraftAlongside;

    @Column(name = "track_id")
    private String trackId;

    @Column(name = "partner_track_id")
    private String partnerTrackId;

    @Column(name = "partner_length_m")
    private Double partnerLengthM;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Outcome outcome;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "zone_id")
    private Zone zone;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alert_id")
    private Alert alert;

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    protected Detection() {}

    public Detection(DetectionEvent e, Verdict verdict, Alert alert) {
        this.detectionId = e.detectionId();
        this.sweepId = e.sweepId();
        this.domain = Domain.parse(e.domain());
        this.detectedAt = e.detectedAt();
        this.imageryStart = e.imageryStart();
        this.imageryEnd = e.imageryEnd();
        this.location = Geo.point(e.lat(), e.lon());
        this.areaKm2 = e.areaKm2();
        this.region = e.region();
        this.district = e.district();
        this.kind = e.kind();
        this.confidence = e.confidence();
        VesselInfo v = e.vessel();
        if (v != null) {
            this.mmsi = v.mmsi();
            this.aisMatched = v.aisMatched();
            this.vesselLengthM = v.lengthM();
            this.vesselLicensed = v.licensed();
            this.vesselSource = v.source();
            this.shipType = v.shipType();
            this.speedKnots = v.speedKnots();
            this.loiterMinutes = v.loiterMinutes();
            this.trackPattern = v.trackPattern();
            this.partnerMmsi = v.partnerMmsi();
            this.partnerShipType = v.partnerShipType();
            this.smallCraftAlongside = v.smallCraftAlongside();
            this.trackId = v.trackId();
            this.partnerTrackId = v.partnerTrackId();
            this.partnerLengthM = v.partnerLengthM();
        }
        this.outcome = verdict.outcome();
        this.zone = verdict.zone();
        this.alert = alert;
    }

    public Long getId() { return id; }
    public String getDetectionId() { return detectionId; }
    public String getSweepId() { return sweepId; }
    public Domain getDomain() { return domain; }
    public Instant getDetectedAt() { return detectedAt; }
    public LocalDate getImageryStart() { return imageryStart; }
    public LocalDate getImageryEnd() { return imageryEnd; }
    public double getLat() { return location.getY(); }
    public double getLon() { return location.getX(); }
    public double getAreaKm2() { return areaKm2; }
    public String getRegion() { return region; }
    public String getDistrict() { return district; }
    public String getKind() { return kind; }
    public double getConfidence() { return confidence; }
    public String getMmsi() { return mmsi; }
    public Boolean getAisMatched() { return aisMatched; }
    public Double getVesselLengthM() { return vesselLengthM; }
    public Boolean getVesselLicensed() { return vesselLicensed; }
    public String getVesselSource() { return vesselSource; }
    public Integer getShipType() { return shipType; }
    public Double getSpeedKnots() { return speedKnots; }
    public Integer getLoiterMinutes() { return loiterMinutes; }
    public String getTrackPattern() { return trackPattern; }
    public String getPartnerMmsi() { return partnerMmsi; }
    public Integer getPartnerShipType() { return partnerShipType; }
    public Integer getSmallCraftAlongside() { return smallCraftAlongside; }
    public String getTrackId() { return trackId; }
    public String getPartnerTrackId() { return partnerTrackId; }
    public Double getPartnerLengthM() { return partnerLengthM; }
    public Outcome getOutcome() { return outcome; }
    public Zone getZone() { return zone; }
    public Alert getAlert() { return alert; }
    public Instant getProcessedAt() { return processedAt; }
}
