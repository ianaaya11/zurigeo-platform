package com.zurigeo.events;

import java.time.Instant;

/** Emitted on every enforcement-case lifecycle change (opened, assigned, status transition). */
public record CaseEvent(
        String eventType,      // OPENED | ASSIGNED | STATUS_CHANGED
        long caseId,
        Long alertId,
        String fromStatus,
        String toStatus,
        String assignee,
        String actor,
        String note,
        Instant occurredAt) {

    public static final String OPENED = "OPENED";
    public static final String ASSIGNED = "ASSIGNED";
    public static final String STATUS_CHANGED = "STATUS_CHANGED";
}
