package com.zurigeo.notification.routing;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.CaseEvent;

/** Decides who hears about what. Pure: no I/O, so every rule is unit-tested. */
@Component
public class Router {

    private static final List<String> SEVERITY_ORDER = List.of("LOW", "MEDIUM", "HIGH");

    private final int minSeverity;

    public Router(NotificationProperties props) {
        this.minSeverity = rank(props.alertMinSeverity());
        if (minSeverity < 0) {
            throw new IllegalStateException("zurigeo.notify.alert-min-severity must be LOW, MEDIUM or HIGH");
        }
    }

    /** RAISED or ESCALATED alerts at or above the threshold go to the duty team. */
    public Optional<Notification> route(AlertEvent e) {
        if (rank(e.severity()) < minSeverity) {
            return Optional.empty();
        }
        String verb = AlertEvent.ESCALATED.equals(e.eventType()) ? "escalated" : "raised";
        String where = e.district() != null ? e.district() + ", " + e.region()
                : e.lat() != null ? "%.4f, %.4f".formatted(e.lat(), e.lon()) : "unknown location";
        return Optional.of(new Notification(
                "alert:%d:%s:%d:%s".formatted(e.alertId(), e.eventType(), e.occurrences(), e.occurredAt()),
                Notification.DUTY_TEAM, e.severity(),
                "[%s] %s alert #%d %s (%s)".formatted(e.severity(), e.domain(), e.alertId(), verb, label(e.type())),
                "%s\nLocation: %s\nOccurrences: %d".formatted(e.message(), where, e.occurrences())));
    }

    /** Assignments go to the assignee. Other case changes are visible in the app; no push needed. */
    public Optional<Notification> route(CaseEvent e) {
        if (!CaseEvent.ASSIGNED.equals(e.eventType()) || e.assignee() == null || e.assignee().isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new Notification(
                "case:%d:%s:%s:%s".formatted(e.caseId(), e.eventType(), e.assignee(), e.occurredAt()),
                e.assignee(), null,
                "Case #%d assigned to you".formatted(e.caseId()),
                "Assigned by %s.%s".formatted(e.actor(), e.note() == null || e.note().isBlank() ? "" : " Note: " + e.note())));
    }

    private static int rank(String severity) {
        return severity == null ? -1 : SEVERITY_ORDER.indexOf(severity.toUpperCase(Locale.ROOT));
    }

    private static String label(String type) {
        return type == null ? "" : type.toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
