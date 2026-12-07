package com.zurigeo.enforcement.alert;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.common.NotFoundException;
import com.zurigeo.enforcement.detection.ScreeningProperties;
import com.zurigeo.enforcement.detection.Verdict;
import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.DetectionEvent;

/**
 * Alert lifecycle. Every change writes an audit row in the same transaction, and every RAISED /
 * ESCALATED change emits an {@link AlertEvent}, which is sent to Kafka only after commit.
 */
@Service
@Transactional(readOnly = true)
public class AlertService {

    public static final String SYSTEM = "system";

    private final AlertRepository alerts;
    private final AlertActionRepository actions;
    private final ApplicationEventPublisher events;
    private final ScreeningProperties props;

    public AlertService(AlertRepository alerts, AlertActionRepository actions, ApplicationEventPublisher events,
                        ScreeningProperties props) {
        this.alerts = alerts;
        this.actions = actions;
        this.events = events;
        this.props = props;
    }

    /**
     * Raises a new alert for the verdict's hotspot, or records a repeat hit on the existing one
     * (possibly escalating severity, or reopening a resolved hotspot that is active again).
     * Must run inside the caller's transaction so the detection and its alert commit together.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Alert raiseOrEscalate(Verdict v, DetectionEvent d) {
        Instant seenAt = d.detectedAt() != null ? d.detectedAt() : Instant.now();
        Optional<Alert> existing = alerts.findByAlertKeyForUpdate(v.alertKey());
        if (existing.isEmpty()) {
            // A concurrent insert of the same key fails on the UNIQUE constraint; the Kafka error
            // handler retries, and the retry finds the row and takes the escalate path.
            Alert a = alerts.save(new Alert(v.alertKey(), v.alertType(), v.severity(), d.region(), d.district(),
                    d.lat(), d.lon(), v.zone(), v.message(), seenAt));
            actions.save(new AlertAction(a.getId(), AlertActionType.RAISED, null, AlertStatus.OPEN,
                    "detection " + d.detectionId(), SYSTEM));
            publish(a, AlertEvent.RAISED, v.message());
            return a;
        }
        Alert a = existing.get();
        boolean reopened = a.reopenOnActivity();
        if (reopened) {
            actions.save(new AlertAction(a.getId(), AlertActionType.REOPEN, AlertStatus.RESOLVED, AlertStatus.OPEN,
                    "new detection " + d.detectionId() + " on a resolved hotspot", SYSTEM));
        }
        Severity before = a.getSeverity();
        boolean escalated = a.recordOccurrence(seenAt, v.severity(), props.escalateAfter());
        if (escalated) {
            actions.save(new AlertAction(a.getId(), AlertActionType.ESCALATED, a.getStatus(), a.getStatus(),
                    "occurrence %d: severity %s -> %s".formatted(a.getOccurrences(), before, a.getSeverity()), SYSTEM));
        }
        if (escalated || reopened) {
            publish(a, AlertEvent.ESCALATED, v.message());
        }
        return a;
    }

    /** A person acknowledges, resolves or reopens an alert. */
    @Transactional
    public Alert act(long id, AlertActionType action, String note, String actor) {
        if (!action.isManual()) {
            throw new IllegalArgumentException(action + " is a system action");
        }
        Alert a = get(id);
        AlertStatus from = a.apply(action);
        actions.save(new AlertAction(a.getId(), action, from, a.getStatus(), note, actor));
        return a;
    }

    /** Side effect of case work: apply the action only if the alert is in a state that allows it. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void actIfAllowed(long id, AlertActionType action, String note, String actor) {
        Alert a = get(id);
        if (action.allowedFrom(a.getStatus())) {
            AlertStatus from = a.apply(action);
            actions.save(new AlertAction(a.getId(), action, from, a.getStatus(), note, actor));
        }
    }

    public Alert get(long id) {
        return alerts.findById(id).orElseThrow(() -> new NotFoundException("Alert", id));
    }

    public Page<Alert> search(Domain domain, AlertStatus status, Severity severity, Pageable pageable) {
        return alerts.search(domain, status, severity, pageable);
    }

    public List<AlertAction> history(long id) {
        get(id);
        return actions.findByAlertIdOrderByCreatedAtAscIdAsc(id);
    }

    private void publish(Alert a, String eventType, String message) {
        events.publishEvent(new AlertEvent(eventType, a.getId(), a.getAlertKey(), a.getDomain().name(),
                a.getType().name(), a.getSeverity().name(), a.getRegion(), a.getDistrict(), a.getLat(), a.getLon(),
                a.getOccurrences(), message, Instant.now()));
    }
}
