package com.zurigeo.enforcement.detection;

import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.zurigeo.enforcement.alert.Alert;
import com.zurigeo.enforcement.alert.AlertService;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.common.Geo;
import com.zurigeo.enforcement.common.NotFoundException;
import com.zurigeo.enforcement.zone.Zone;
import com.zurigeo.enforcement.zone.ZoneRepository;
import com.zurigeo.events.DetectionEvent;

/** detect -> screen against zones -> alert. Same pipeline for mining patches and vessels. */
@Service
@Transactional(readOnly = true)
public class DetectionService {

    private static final Logger log = LoggerFactory.getLogger(DetectionService.class);

    private final DetectionRepository detections;
    private final ZoneRepository zones;
    private final Screening screening;
    private final AlertService alerts;

    public DetectionService(DetectionRepository detections, ZoneRepository zones, Screening screening,
                            AlertService alerts) {
        this.detections = detections;
        this.zones = zones;
        this.screening = screening;
        this.alerts = alerts;
    }

    /**
     * Screens one detection. Idempotent on {@code detectionId}: a re-delivered or re-pulled detection
     * returns the stored result and does not count twice toward escalation.
     */
    @Transactional
    public Detection ingest(DetectionEvent e) {
        validate(e);
        Optional<Detection> seen = detections.findByDetectionId(e.detectionId());
        if (seen.isPresent()) {
            log.debug("Detection {} already processed; skipping", e.detectionId());
            return seen.get();
        }
        Domain domain = Domain.parse(e.domain());
        List<Zone> covering = zones.findCovering(domain.name(), e.lat(), e.lon());
        Verdict verdict = screening.screen(e, covering);
        Alert alert = verdict.raisesAlert() ? alerts.raiseOrEscalate(verdict, e) : null;
        Detection saved = detections.save(new Detection(e, verdict, alert));
        log.info("Detection {} [{}] -> {}{}", e.detectionId(), domain, verdict.outcome(),
                alert == null ? "" : " (alert " + alert.getId() + ", " + alert.getSeverity() + ")");
        return saved;
    }

    public Detection get(long id) {
        return detections.findById(id).orElseThrow(() -> new NotFoundException("Detection", id));
    }

    public Page<Detection> search(Domain domain, Outcome outcome, Long alertId, Pageable pageable) {
        return detections.search(domain, outcome, alertId, pageable);
    }

    /** Malformed events are rejected with IllegalArgumentException, which the listener does NOT retry. */
    static void validate(DetectionEvent e) {
        if (e == null) {
            throw new IllegalArgumentException("detection event is null");
        }
        require(e.detectionId() != null && !e.detectionId().isBlank(), "detectionId is required");
        Domain.parse(e.domain());
        require(e.detectedAt() != null, "detectedAt is required");
        require(e.imageryStart() != null && e.imageryEnd() != null, "imageryStart and imageryEnd are required");
        require(!e.imageryEnd().isBefore(e.imageryStart()), "imageryEnd is before imageryStart");
        Geo.requireLatLon(e.lat(), e.lon());
        require(e.areaKm2() >= 0, "areaKm2 must be >= 0");
        require(e.kind() != null && !e.kind().isBlank(), "kind is required");
        require(e.confidence() >= 0 && e.confidence() <= 1, "confidence must be within 0..1");
    }

    private static void require(boolean ok, String message) {
        if (!ok) {
            throw new IllegalArgumentException(message);
        }
    }
}
